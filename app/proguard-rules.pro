# Preserve line number information for debugging stack traces.
-keepattributes SourceFile,LineNumberTable
-renamesourcefileattribute SourceFile

-keep class com.chaquo.python.** { *; }

# Kotlin Serialization (used for Navigation routes)
-keepattributes *Annotation*, InnerClasses, Signature
-dontnote kotlinx.serialization.AnnotationsKt
-keepclassmembers class com.renx86.gdlapp.** {
    *** Companion;
}
-keepclasseswithmembers class com.renx86.gdlapp.** {
    kotlinx.serialization.KSerializer serializer(...);
}
-keep,includedescriptorclasses class com.renx86.gdlapp.**$$serializer { *; }
-keepclassmembers @kotlinx.serialization.Serializable class com.renx86.gdlapp.** {
    public static ** INSTANCE;
    private static final kotlin.Lazy $cachedSerializer$delegate;
}

# Room (entities and DAOs use reflection)
-keep class com.renx86.gdlapp.data.db.** { *; }

# Hilt generated classes
-keep class dagger.hilt.** { *; }
-keep class * extends dagger.hilt.android.internal.managers.** { *; }
