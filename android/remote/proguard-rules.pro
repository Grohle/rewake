# Methods the web panel calls through window.RewakeRemote
-keepclassmembers class app.rewake.remote.Bridge { @android.webkit.JavascriptInterface <methods>; }
-dontwarn org.jetbrains.annotations.**
