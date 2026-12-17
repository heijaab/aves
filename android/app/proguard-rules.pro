# cf https://developer.android.com/topic/performance/app-optimization/add-keep-rules

# e.g. com.drew.metadata.exif.ExifSubIFDDirectory
-keep class com.drew.metadata.**{ *; }

-keep class org.beyka.tiffbitmapfactory.**{ *; }

-keep class org.mp4parser.**{ *; }

# referenced from: com.google.crypto.tink
-dontwarn com.google.errorprone.annotations.**
-dontwarn javax.annotation.**

-keep class ai.onnxruntime.** { *; }

-keep class com.google.mlkit.** { *; }
-keep class com.google.firebase.components.** { *; }
-keep class deckers.thibault.aves.OfflineAI { *; }
-keepattributes SourceFile,LineNumberTable
