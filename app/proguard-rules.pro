-keep class is.xyz.mpv.** { *; }
-keep class io.github.jukomu.jmcomic.android.support.AndroidImageProcessor { *; }
-keep interface io.github.jukomu.jmcomic.core.image.spi.ImageProcessor { *; }
# The JM desktop fallback references AWT. Android registers its Bitmap provider via SPI.
-dontwarn java.awt.Graphics2D
-dontwarn java.awt.Image
-dontwarn java.awt.image.BufferedImage
-dontwarn java.awt.image.ImageObserver
-dontwarn java.awt.image.RenderedImage
-dontwarn javax.imageio.ImageIO
-keep class io.github.jukomu.jmcomic.api.model.** { *; }
-keep class io.github.jukomu.jmcomic.core.net.model.** { *; }
-keepattributes Signature,InnerClasses,EnclosingMethod,*Annotation*
-keepclassmembers,allowobfuscation class * {
    @com.google.gson.annotations.SerializedName <fields>;
}
