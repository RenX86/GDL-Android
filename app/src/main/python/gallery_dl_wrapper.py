import importlib
import os
import sys
import json
import logging
import threading

_initialized = False
_active_engine_dir = None
_logging_initialized = False

_cancel_lock = threading.Lock()
_cancelled_jobs = set()


def _purge_gallery_dl_modules():
    for k in [k for k in sys.modules if k == "gallery_dl" or k.startswith("gallery_dl.")]:
        del sys.modules[k]


def _apply_engine_path(engine_dir):
    global _active_engine_dir
    if _active_engine_dir and _active_engine_dir in sys.path:
        sys.path.remove(_active_engine_dir)

    if engine_dir and os.path.exists(engine_dir):
        if engine_dir not in sys.path:
            sys.path.insert(0, engine_dir)
        _active_engine_dir = engine_dir
    else:
        _active_engine_dir = None


def _ensure_logging():
    """Configure gallery-dl root logging once per process (avoids StreamHandler leaks)."""
    global _logging_initialized
    from gallery_dl import output
    root = logging.getLogger()
    if _logging_initialized and root.handlers:
        return
    for h in list(root.handlers):
        root.removeHandler(h)
    output.initialize_logging(logging.INFO)
    output.configure_logging(logging.INFO)
    _logging_initialized = True


def set_engine_path(engine_dir: str = None) -> str:
    """Set custom engine path and reload gallery-dl dynamically.
    On failure the previous engine is restored."""
    global _initialized, _logging_initialized
    prev_dir = _active_engine_dir
    _apply_engine_path(engine_dir)
    _purge_gallery_dl_modules()
    importlib.invalidate_caches()
    _initialized = False
    _logging_initialized = False

    try:
        import gallery_dl
        _ensure_logging()
        return getattr(gallery_dl, "__version__", "unknown")
    except Exception as e:
        err = f"error: {str(e)}"
        _purge_gallery_dl_modules()
        _apply_engine_path(prev_dir)
        importlib.invalidate_caches()
        try:
            import gallery_dl  # noqa: F401  (best-effort restore of previous engine)
        except Exception:
            pass
        return err


def get_engine_version() -> str:
    try:
        import gallery_dl
        return getattr(gallery_dl, "__version__", "unknown")
    except Exception as e:
        return f"error: {str(e)}"


def initialize(files_dir: str, download_dir: str, engine_dir: str = None):
    global _initialized
    target_engine = engine_dir if (engine_dir and os.path.exists(engine_dir)) else None
    if target_engine != _active_engine_dir:
        res = set_engine_path(target_engine)
        if res.startswith("error:"):
            raise RuntimeError(res)

    from gallery_dl import config
    _ensure_logging()

    # Fix paths so gallery-dl doesn't crash trying to expand '~'
    os.environ["HOME"] = files_dir
    os.environ["XDG_CONFIG_HOME"] = files_dir

    config.clear()
    config.set(("extractor",), "base-directory", download_dir)
    config.set(("extractor",), "path-restrict", "unix")
    # Prevent gallery-dl from overwriting cookies.txt on finalize (avoids racing with UI cookie edits/clear)
    config.set(("extractor",), "cookies-update", False)
    # We purposefully DO NOT set the "directory" config.
    # gallery-dl's default maps to "Site/Username" for almost all sites.
    config.set(("extractor",), "postprocessors", [])  # Disable exec/ffmpeg

    _initialized = True


def set_cookies(cookie_file_path: str):
    """Tell gallery-dl to use a Netscape-format cookies.txt file (read-only)."""
    from gallery_dl import config
    if os.path.exists(cookie_file_path):
        config.set(("extractor",), "cookies", cookie_file_path)
        config.set(("extractor",), "cookies-update", False)


def set_user_agent(user_agent: str):
    """Set a custom User-Agent to match the WebView session (extractors AND downloader)."""
    from gallery_dl import config
    if user_agent:
        config.set(("extractor",), "user-agent", user_agent)
        config.set(("downloader", "http"), "headers", {"User-Agent": user_agent})


def set_archive(archive_file_path: str):
    """Tell gallery-dl to track downloads in a sqlite3 archive to prevent duplicates."""
    from gallery_dl import config
    config.set(("extractor",), "archive", archive_file_path)


def clear_archive():
    """Remove the archive setting so gallery-dl won't deduplicate."""
    from gallery_dl import config
    config.set(("extractor",), "archive", None)


def cancel_job(job_id: str):
    """Request cooperative cancellation of a running job (thread-safe)."""
    if not job_id:
        return
    with _cancel_lock:
        _cancelled_jobs.add(job_id)


def clear_cancel(job_id: str):
    with _cancel_lock:
        _cancelled_jobs.discard(job_id)


def _is_cancelled(job_id: str) -> bool:
    if not job_id:
        return False
    with _cancel_lock:
        return job_id in _cancelled_jobs


def _terminate_extraction():
    """Raise TerminateExtraction so nested child/queue jobs abort completely."""
    from gallery_dl import exception
    raise exception.TerminateExtraction()


class _ErrorCollector(logging.Handler):
    def __init__(self):
        super().__init__(level=logging.WARNING)
        self.messages = []

    def emit(self, record):
        try:
            msg = record.getMessage()
            if msg:
                self.messages.append(msg)
        except Exception:
            pass


def get_info(url: str, job_id: str = "") -> str:
    if not _initialized:
        raise RuntimeError("Call initialize() first")

    from gallery_dl import exception, job
    results = []
    state = {"cancelled": False}

    class InfoJob(job.DataJob):
        def handle_url(self, url, kwdict, fallback=None):
            if _is_cancelled(job_id):
                state["cancelled"] = True
                _terminate_extraction()
            results.append({
                "url": url,
                "filename": kwdict.get("filename", ""),
                "extension": kwdict.get("extension", ""),
                "category": kwdict.get("category", ""),
            })
            if len(results) >= 20:
                _terminate_extraction()

    try:
        info_job = InfoJob(url, file=None)
        info_job.run()
        exc = getattr(info_job, "exception", None)
        if exc is not None and not state["cancelled"] and len(results) == 0:
            if isinstance(exc, exception.NoExtractorError):
                return json.dumps({"error": "Unsupported URL"})
            return json.dumps({"error": str(exc) or exc.__class__.__name__})
    except exception.NoExtractorError:
        return json.dumps({"error": "Unsupported URL"})
    except exception.TerminateExtraction:
        pass
    except Exception as e:
        return json.dumps({"error": str(e) or e.__class__.__name__})
    finally:
        clear_cancel(job_id)

    if state["cancelled"]:
        return json.dumps({"error": "Cancelled"})
    return json.dumps({"count": len(results), "items": results[:20]})


def _describe_exit_code(ret: int, messages) -> str:
    """Decode gallery-dl Job.status bitmask (verified against gallery_dl/exception.py & job.py)."""
    if messages:
        return messages[-1]
    if ret & 16:
        return "Authentication required or failed"
    if ret & 8:
        return "Site challenge or CAPTCHA required"
    if ret & 4:
        return "HTTP or extraction error"
    if ret & (32 | 64):
        return "Unsupported URL or input error"
    if ret & 128:
        return "Network or storage I/O error"
    return f"gallery-dl exited with error code {ret}"


def download(url: str, job_id: str = "") -> str:
    if not _initialized:
        raise RuntimeError("Call initialize() first")

    if _is_cancelled(job_id):
        clear_cancel(job_id)
        return json.dumps({"status": "cancelled", "message": "Cancelled by user"})

    from gallery_dl import exception, job

    class CancellableDownloadJob(job.DownloadJob):
        def handle_url(self, url, kwdict):
            if _is_cancelled(job_id):
                _terminate_extraction()
            return super().handle_url(url, kwdict)

        def handle_directory(self, kwdict):
            if _is_cancelled(job_id):
                _terminate_extraction()
            return super().handle_directory(kwdict)

        def handle_queue(self, url, kwdict):
            if _is_cancelled(job_id):
                _terminate_extraction()
            return super().handle_queue(url, kwdict)

    collector = _ErrorCollector()
    root_logger = logging.getLogger()
    root_logger.addHandler(collector)
    try:
        ret = CancellableDownloadJob(url).run()
        if _is_cancelled(job_id):
            return json.dumps({"status": "cancelled", "message": "Cancelled by user"})
        if ret:
            return json.dumps({
                "status": "error",
                "return_code": ret,
                "message": _describe_exit_code(ret, collector.messages),
            })
        return json.dumps({"status": "ok", "return_code": 0})
    except exception.TerminateExtraction:
        return json.dumps({"status": "cancelled", "message": "Cancelled by user"})
    except exception.NoExtractorError:
        return json.dumps({"status": "error", "message": "Unsupported URL"})
    except Exception as e:
        if _is_cancelled(job_id):
            return json.dumps({"status": "cancelled", "message": "Cancelled by user"})
        return json.dumps({"status": "error", "message": str(e) or e.__class__.__name__})
    finally:
        root_logger.removeHandler(collector)
        clear_cancel(job_id)
