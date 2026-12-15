-keepattributes *Annotation*,Signature,InnerClasses,EnclosingMethod
-keep class io.github.cloudmail.ui.component.HtmlMailJsBridge { *; }
-keepclassmembers class * {
    @android.webkit.JavascriptInterface <methods>;
}
-dontwarn okhttp3.**
-dontwarn okio.**
-dontwarn javax.annotation.**
