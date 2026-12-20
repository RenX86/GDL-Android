import datetime
import hashlib
import importlib
import os
import re
import sqlite3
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
    # Android external storage / SAF enforces Windows-style forbidden characters (: ? * " < > | \)
    config.set(("extractor",), "path-restrict", "windows")
    config.set(("extractor",), "path-strip", "windows")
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


_BASE62_ALPHABET = "0123456789abcdefghijklmnopqrstuvwxyzABCDEFGHIJKLMNOPQRSTUVWXYZ"
_VIDEO_EXTENSIONS = frozenset({"mp4", "webm", "mkv", "mov", "m4v", "avi", "flv", "ts", "gifv"})
_AUDIO_EXTENSIONS = frozenset({"mp3", "m4a", "ogg", "opus", "flac", "wav", "aac"})
_WHITESPACE_RE = re.compile(r"\s+")
_NON_ID_RE = re.compile(r"[^0-9A-Za-z_-]+")


def _encode_base62(num: int) -> str:
    if num <= 0:
        return "0"
    chars = []
    while num:
        num, rem = divmod(num, 62)
        chars.append(_BASE62_ALPHABET[rem])
    return "".join(reversed(chars))


def _clean_label_text(value, max_len: int = 40) -> str:
    if not value:
        return ""
    text = _WHITESPACE_RE.sub(" ", str(value)).strip().lstrip("@").strip()
    if len(text) > max_len:
        text = text[:max_len].rstrip(" .")
    return text


def _pick_dict_name(obj) -> str:
    if isinstance(obj, dict):
        for key in ("username", "account", "handle", "uniqueId", "name", "nick", "id"):
            val = obj.get(key)
            if isinstance(val, (str, int)) and str(val).strip():
                return str(val)
        return ""
    if isinstance(obj, (str, int)):
        return str(obj)
    return ""


def _extract_creator(kwdict: dict) -> str:
    """Extract a clean human-readable creator/username across extractors."""
    for key in ("username", "blog_name", "uploader", "creator", "channel"):
        val = _clean_label_text(_pick_dict_name(kwdict.get(key)))
        if val:
            return val

    for key in ("author", "user", "userinfo", "pinner", "owner"):
        val = _clean_label_text(_pick_dict_name(kwdict.get(key)))
        if val:
            return val

    artist = kwdict.get("artist")
    if isinstance(artist, (list, tuple)) and artist:
        val = _clean_label_text(_pick_dict_name(artist[0]))
        if val:
            return val
    elif artist:
        val = _clean_label_text(_pick_dict_name(artist))
        if val:
            return val

    board = kwdict.get("board")
    if isinstance(board, dict):
        val = _clean_label_text(_pick_dict_name(board.get("owner")))
        if val:
            return val

    return ""


def _detect_content_type(kwdict: dict, bare_ext: str) -> str:
    """Map extractor metadata into a clear human-readable label (Reel, Post, Story, Video, etc.)."""
    category = str(kwdict.get("category") or "").lower()
    subcategory = str(kwdict.get("subcategory") or "").lower()
    item_type = str(kwdict.get("type") or "").lower()

    if category == "instagram":
        if item_type == "reel" or subcategory == "reels":
            return "Reel"
        if item_type == "story" or subcategory == "stories":
            return "Story"
        if item_type == "highlight" or subcategory == "highlights":
            return "Highlight"
        if item_type == "cover":
            return "Cover"
        if subcategory == "avatar":
            return "Avatar"
        # gallery-dl marks a single-video Reel as type="post" when clips_metadata/music_metadata
        # adds a second (un-downloaded) audio entry to _files; detect standalone videos as Reel.
        if not kwdict.get("sidecar_media_id") and bare_ext in _VIDEO_EXTENSIONS:
            return "Reel"
        return "Post"

    if category == "pinterest":
        return "Pin"

    # Explicit type/subcategory matches across sites
    for token in (item_type, subcategory):
        if not token:
            continue
        if "reel" in token:
            return "Reel"
        if "highlight" in token:
            return "Highlight"
        if "story" in token or "stories" in token:
            return "Story"
        if "short" in token:
            return "Short"
        if "clip" in token:
            return "Clip"
        if "avatar" in token:
            return "Avatar"
        if "banner" in token or "header" in token:
            return "Banner"
        if "cover" in token:
            return "Cover"

    if bare_ext in _VIDEO_EXTENSIONS:
        return "Video"
    if bare_ext in _AUDIO_EXTENSIONS:
        return "Audio"
    return "Post"


def _shorten_id(raw) -> str:
    """Return a compact, deterministic short ID (base62 for huge numeric IDs, sha1[:8] for long strings)."""
    text = str(raw).strip()
    if not text:
        return ""
    if text.isdigit():
        if len(text) <= 10:
            return text
        return _encode_base62(int(text))
    cleaned = _NON_ID_RE.sub("", text)
    if cleaned and len(cleaned) <= 12:
        return cleaned
    return hashlib.sha1(text.encode("utf-8")).hexdigest()[:8]


def _extract_short_id(kwdict: dict) -> str:
    """Pick the most meaningful unique short identifier for an item."""
    category = str(kwdict.get("category") or "").lower()
    item_type = str(kwdict.get("type") or "").lower()

    # For Instagram stories/highlights, prefer item-level shortcode so each slide has a stable unique ID.
    # For Instagram carousels/posts/reels, prefer post_shortcode so carousel slides group together cleanly.
    if category == "instagram":
        if item_type in ("story", "highlight", "cover"):
            priority = ("shortcode", "media_id", "post_shortcode", "post_id")
        else:
            priority = ("post_shortcode", "sidecar_shortcode", "shortcode", "post_id", "media_id")
    else:
        priority = (
            "post_shortcode",
            "shortcode",
            "code",
            "tweet_id",
            "submission_id",
            "post_id",
            "media_id",
            "gallery_id",
            "id",
            "index",
            "filename",
        )

    base_id = ""
    for key in priority:
        val = kwdict.get(key)
        if val is not None and str(val).strip():
            base_id = _shorten_id(val)
            if base_id:
                break

    # ArtStation / multi-asset submissions can share submission_id across assets
    asset = kwdict.get("asset")
    if isinstance(asset, dict) and asset.get("id") is not None:
        asset_short = _shorten_id(asset["id"])
        if asset_short and asset_short != base_id:
            base_id = f"{base_id}-{asset_short}" if base_id else asset_short

    if not base_id:
        fallback_seed = "|".join(
            str(kwdict.get(k) or "") for k in ("category", "url", "filename", "num")
        )
        base_id = hashlib.sha1(fallback_seed.encode("utf-8")).hexdigest()[:8]

    return base_id


def _extract_item_index(kwdict: dict) -> str:
    """Return '_N' suffix ONLY for 2nd+ items in multi-item posts/carousels (never '(1)')."""
    category = str(kwdict.get("category") or "").lower()
    item_type = str(kwdict.get("type") or "").lower()

    # Stories/highlights already use unique per-slide shortcode/media_id
    if category == "instagram" and item_type in ("story", "highlight", "cover"):
        return ""

    num = kwdict.get("num")
    if not isinstance(num, int):
        return ""

    if category == "pixiv":
        # Pixiv num is 0-based (0 -> no suffix, 1 -> _2, 2 -> _3)
        return f"_{num + 1}" if num > 0 else ""

    # 1-based num: first item has no suffix; subsequent items get _2, _3, ...
    return f"_{num}" if num > 1 else ""


def _format_readable_filename(kwdict: dict) -> str:
    """Build a human-readable filename like 'Reel by artist - C8xK9pQ2.mp4' or 'Post by artist - C8xK9pQ2 (1).jpg'."""
    ext = str(kwdict.get("extension") or "").strip()
    bare_ext = ext.rsplit(".", 1)[-1].lower() if ext else ""

    kind = _detect_content_type(kwdict, bare_ext)
    creator = _extract_creator(kwdict)
    short_id = _extract_short_id(kwdict)
    index_suffix = _extract_item_index(kwdict)

    if creator:
        stem = f"{kind} by {creator} - {short_id}{index_suffix}"
    else:
        stem = f"{kind} - {short_id}{index_suffix}"

    return f"{stem}.{ext}" if ext else stem


def _derive_profile_url(category: str, creator: str, kwdict: dict) -> str:
    """Derive a canonical creator profile URL from extractor metadata."""
    cat = (category or "").lower().strip()
    user = (creator or "").strip()
    if not cat or not user:
        return ""

    if cat == "instagram":
        return f"https://www.instagram.com/{user}/"
    if cat == "twitter":
        return f"https://x.com/{user}"
    if cat == "tiktok":
        return f"https://www.tiktok.com/@{user}"
    if cat == "pixiv":
        user_obj = kwdict.get("user")
        uid = user_obj.get("id") if isinstance(user_obj, dict) else kwdict.get("user_id")
        if uid:
            return f"https://www.pixiv.net/users/{uid}"
        return ""
    if cat == "reddit":
        return f"https://www.reddit.com/user/{user}/"
    if cat == "bluesky":
        return f"https://bsky.app/profile/{user}"
    if cat == "pinterest":
        return f"https://www.pinterest.com/{user}/"
    if cat == "tumblr":
        return f"https://{user}.tumblr.com/"
    if cat == "artstation":
        return f"https://www.artstation.com/{user}"
    if cat == "deviantart":
        return f"https://www.deviantart.com/{user}"
    if cat == "kemono":
        service = str(kwdict.get("service") or "").strip()
        uid = str(kwdict.get("user") or "").strip()
        if service and uid:
            return f"https://kemono.su/{service}/user/{uid}"
        return ""
    return ""


def _extract_post_id(kwdict: dict) -> str:
    """Extract a canonical post-level ID (shared across carousel slides)."""
    category = str(kwdict.get("category") or "").lower()
    item_type = str(kwdict.get("type") or "").lower()

    if category == "instagram":
        if item_type in ("story", "highlight", "cover"):
            keys = ("media_id", "shortcode", "post_id", "post_shortcode")
        else:
            keys = ("post_id", "sidecar_media_id", "post_shortcode", "media_id", "shortcode")
    else:
        keys = ("tweet_id", "post_id", "submission_id", "gallery_id", "id", "media_id", "shortcode", "post_shortcode")

    for key in keys:
        val = kwdict.get(key)
        if val is not None and str(val).strip():
            return str(val).strip()
    return _extract_short_id(kwdict)


def _extract_post_url(kwdict: dict, fallback_url: str = "") -> str:
    """Extract or construct a downloadable post URL for a discovered post."""
    for key in ("post_url", "webpage_url", "permalink"):
        val = kwdict.get(key)
        if isinstance(val, str) and val.startswith(("http://", "https://")):
            return val

    cat = str(kwdict.get("category") or "").lower()
    creator = _extract_creator(kwdict)

    if cat == "instagram":
        item_type = str(kwdict.get("type") or "").lower()
        code = kwdict.get("post_shortcode") or kwdict.get("shortcode")
        if item_type == "reel" and code:
            return f"https://www.instagram.com/reel/{code}/"
        if item_type == "story" and creator and kwdict.get("media_id"):
            return f"https://www.instagram.com/stories/{creator}/{kwdict['media_id']}/"
        if code:
            return f"https://www.instagram.com/p/{code}/"
    elif cat == "twitter":
        tid = kwdict.get("tweet_id")
        if tid:
            handle = creator or "i"
            return f"https://x.com/{handle}/status/{tid}"
    elif cat == "pixiv":
        pid = kwdict.get("id")
        if pid:
            return f"https://www.pixiv.net/artworks/{pid}"
    elif cat == "tiktok":
        tid = kwdict.get("id")
        if tid and creator:
            return f"https://www.tiktok.com/@{creator}/video/{tid}"
    elif cat == "reddit":
        rid = kwdict.get("id")
        if rid:
            return f"https://www.reddit.com/comments/{rid}"
    elif cat == "pinterest":
        pid = kwdict.get("id")
        if pid:
            return f"https://www.pinterest.com/pin/{pid}/"
    elif cat == "bluesky":
        pid = kwdict.get("post_id")
        if pid and creator:
            return f"https://bsky.app/profile/{creator}/post/{pid}"
    elif cat == "artstation":
        sid = kwdict.get("hash_id") or kwdict.get("submission_id") or kwdict.get("id")
        if sid:
            return f"https://www.artstation.com/artwork/{sid}"
    elif cat == "tumblr":
        pid = kwdict.get("id")
        if pid and creator:
            return f"https://{creator}.tumblr.com/post/{pid}"
    elif cat == "deviantart":
        url = kwdict.get("url")
        if isinstance(url, str) and url.startswith(("http://", "https://")):
            return url

    return fallback_url


def _extract_thumbnail_url(kwdict: dict, media_url: str, bare_ext: str) -> str:
    for key in ("display_url", "thumbnail", "thumbnail_url", "preview_url", "thumb", "cover", "image_url"):
        val = kwdict.get(key)
        if isinstance(val, str) and val.startswith(("http://", "https://")):
            return val
        if isinstance(val, dict):
            nested = val.get("url") or val.get("src")
            if isinstance(nested, str) and nested.startswith(("http://", "https://")):
                return nested

    if bare_ext not in _VIDEO_EXTENSIONS and bare_ext not in _AUDIO_EXTENSIONS:
        if isinstance(media_url, str) and media_url.startswith(("http://", "https://")):
            return media_url
    return ""


def _extract_caption(kwdict: dict, max_len: int = 140) -> str:
    for key in ("title", "description", "content", "highlight_title", "caption", "summary"):
        val = kwdict.get(key)
        if isinstance(val, str) and val.strip():
            # Keep first meaningful line, collapse spaces
            first_line = next((ln.strip() for ln in val.splitlines() if ln.strip()), "")
            cleaned = _WHITESPACE_RE.sub(" ", first_line).strip()
            if len(cleaned) > max_len:
                cleaned = cleaned[: max_len - 1].rstrip() + "…"
            return cleaned
    return ""


def _extract_post_timestamp_ms(kwdict: dict) -> int:
    for key in ("post_date", "date", "created_at", "timestamp"):
        val = kwdict.get(key)
        if val is None:
            continue
        if isinstance(val, datetime.datetime):
            if val.tzinfo is None:
                val = val.replace(tzinfo=datetime.timezone.utc)
            return int(val.timestamp() * 1000)
        if isinstance(val, (int, float)) and val > 0:
            return int(val * 1000) if val < 10_000_000_000 else int(val)
        if isinstance(val, str) and val.strip():
            try:
                parsed = datetime.datetime.fromisoformat(val.strip().replace("Z", "+00:00"))
                if parsed.tzinfo is None:
                    parsed = parsed.replace(tzinfo=datetime.timezone.utc)
                return int(parsed.timestamp() * 1000)
            except Exception:
                continue
    return 0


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


def fetch_recent_posts(
    profile_url: str,
    stop_at_id: str = "",
    max_posts: int = 15,
    archive_path: str = "",
    job_id: str = "",
) -> str:
    """
    Scan a creator's feed newest-first without downloading media.
    Groups carousel slides into single post entries, skips pinned posts when checking stop_at_id,
    and checks archive.sqlite3 read-only to mark already-downloaded items.
    """
    if not _initialized:
        raise RuntimeError("Call initialize() first")

    if _is_cancelled(job_id):
        clear_cancel(job_id)
        return json.dumps({"status": "cancelled", "message": "Cancelled by user"})

    from gallery_dl import exception, formatter, job

    cap = max(1, min(int(max_posts or 15), 30))
    stop_id = (stop_at_id or "").strip()

    archive_con = None
    archive_cur = None
    if archive_path and os.path.exists(archive_path):
        try:
            archive_con = sqlite3.connect(f"file:{archive_path}?mode=ro", uri=True, timeout=5)
            archive_cur = archive_con.cursor()
        except Exception:
            archive_con = None
            archive_cur = None

    def _is_in_archive(extr, kwdict) -> bool:
        if archive_cur is None:
            return False
        archive_fmt = getattr(extr, "archive_fmt", None)
        if not archive_fmt:
            return False
        try:
            prefix = getattr(extr, "category", "") or ""
            key = formatter.parse(prefix + archive_fmt).format_map(kwdict)
            row = archive_cur.execute("SELECT 1 FROM archive WHERE entry = ? LIMIT 1", (key,)).fetchone()
            return row is not None
        except Exception:
            return False

    posts_order = []
    posts_by_id = {}
    creator_info = {"platform": "", "username": "", "profile_url": profile_url}
    state = {"cancelled": False, "done": False, "error": None}

    class FeedScanJob(job.DataJob):
        def handle_queue_resolve(self, url, kwdict):
            if _is_cancelled(job_id):
                state["cancelled"] = True
                _terminate_extraction()
            if state["done"]:
                _terminate_extraction()
            if cls := kwdict.get("_extractor"):
                extr = cls.from_url(url)
            else:
                from gallery_dl import extractor as _extr_mod
                extr = _extr_mod.find(url)
            if not extr:
                return
            child = self.__class__(extr, self, None, self.ascii, self.resolve - 1)
            child.run()
            if child.exception is not None and state["error"] is None and not state["done"] and not state["cancelled"]:
                state["error"] = child.exception

        def handle_url(self, url, kwdict, fallback=None):
            if _is_cancelled(job_id):
                state["cancelled"] = True
                _terminate_extraction()
            if state["done"]:
                _terminate_extraction()

            cat = str(kwdict.get("category") or getattr(self.extractor, "category", "") or "").lower()
            creator = _extract_creator(kwdict)
            if cat and not creator_info["platform"]:
                creator_info["platform"] = cat
            if creator and not creator_info["username"]:
                creator_info["username"] = creator
            derived = _derive_profile_url(cat, creator, kwdict)
            if derived and creator_info["profile_url"] == profile_url:
                creator_info["profile_url"] = derived

            post_id = _extract_post_id(kwdict)
            pinned = bool(kwdict.get("pinned"))

            # Stop immediately once we reach the previously-seen non-pinned post
            if stop_id and not pinned and post_id == stop_id:
                state["done"] = True
                _terminate_extraction()

            if post_id in posts_by_id:
                entry = posts_by_id[post_id]
                entry["media_count"] += 1
                if _is_in_archive(self.extractor, kwdict):
                    entry["already_downloaded"] = True
                return

            # Stop once we already have `cap` distinct posts and encounter the next post
            if len(posts_order) >= cap:
                state["done"] = True
                _terminate_extraction()

            ext = str(kwdict.get("extension") or "").strip()
            bare_ext = ext.rsplit(".", 1)[-1].lower() if ext else ""
            post_url = _extract_post_url(kwdict, url)
            thumb_url = _extract_thumbnail_url(kwdict, url, bare_ext)

            entry = {
                "post_id": post_id,
                "short_id": _extract_short_id(kwdict),
                "post_url": post_url,
                "content_type": _detect_content_type(kwdict, bare_ext),
                "thumbnail_url": thumb_url,
                "caption": _extract_caption(kwdict),
                "media_count": 1,
                "post_date": _extract_post_timestamp_ms(kwdict),
                "pinned": pinned,
                "already_downloaded": _is_in_archive(self.extractor, kwdict),
            }
            posts_by_id[post_id] = entry
            posts_order.append(entry)

    collector = _ErrorCollector()
    root_logger = logging.getLogger()
    root_logger.addHandler(collector)
    try:
        scan_job = FeedScanJob(profile_url, file=None, resolve=2)
        scan_job.run()
        exc = getattr(scan_job, "exception", None) or state["error"]
        if state["cancelled"] or _is_cancelled(job_id):
            return json.dumps({"status": "cancelled", "message": "Cancelled by user"})
        if exc is not None and not state["done"] and len(posts_order) == 0:
            if isinstance(exc, exception.NoExtractorError):
                return json.dumps({"status": "error", "message": "Unsupported profile URL"})
            msg = collector.messages[-1] if collector.messages else (str(exc) or exc.__class__.__name__)
            return json.dumps({"status": "error", "message": msg})
        if len(posts_order) == 0 and collector.messages:
            return json.dumps({"status": "error", "message": collector.messages[-1]})
        return json.dumps({
            "status": "ok",
            "creator": creator_info,
            "posts": posts_order,
        })
    except exception.NoExtractorError:
        return json.dumps({"status": "error", "message": "Unsupported profile URL"})
    except exception.TerminateExtraction:
        if state["cancelled"] or _is_cancelled(job_id):
            return json.dumps({"status": "cancelled", "message": "Cancelled by user"})
        return json.dumps({
            "status": "ok",
            "creator": creator_info,
            "posts": posts_order,
        })
    except Exception as e:
        if state["cancelled"] or _is_cancelled(job_id):
            return json.dumps({"status": "cancelled", "message": "Cancelled by user"})
        msg = collector.messages[-1] if collector.messages else (str(e) or e.__class__.__name__)
        return json.dumps({"status": "error", "message": msg})
    finally:
        root_logger.removeHandler(collector)
        clear_cancel(job_id)
        if archive_con is not None:
            try:
                archive_con.close()
            except Exception:
                pass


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

    observed_creators = {}

    class CancellableDownloadJob(job.DownloadJob):
        def initialize(self, kwdict=None):
            super().initialize(kwdict)
            if self.pathfmt is not None:
                self.pathfmt.filename_conditions = None
                self.pathfmt.filename_formatter = _format_readable_filename

        def handle_url(self, url, kwdict):
            if _is_cancelled(job_id):
                _terminate_extraction()
            try:
                cat = str(kwdict.get("category") or "").lower()
                creator = _extract_creator(kwdict)
                if cat and creator and len(observed_creators) < 10:
                    profile = _derive_profile_url(cat, creator, kwdict)
                    if profile:
                        key = (cat, creator.lower())
                        pid = _extract_post_id(kwdict)
                        pdate = _extract_post_timestamp_ms(kwdict)
                        pinned = bool(kwdict.get("pinned"))
                        existing = observed_creators.get(key)
                        if existing is None:
                            observed_creators[key] = {
                                "platform": cat,
                                "username": creator,
                                "profile_url": profile,
                                "latest_post_id": "" if pinned else pid,
                                "latest_post_date": 0 if pinned else pdate,
                            }
                        elif not pinned and pdate >= existing["latest_post_date"]:
                            existing["latest_post_id"] = pid
                            existing["latest_post_date"] = pdate
            except Exception:
                pass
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
                "creators": list(observed_creators.values()),
            })
        return json.dumps({
            "status": "ok",
            "return_code": 0,
            "creators": list(observed_creators.values()),
        })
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
