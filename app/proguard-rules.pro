-keep class io.github.syedtahseen.geohook.ui.viewmodel.MainViewModel{*;}
-keepnames class io.github.syedtahseen.geohook.ui.viewmodel.MainViewModel.**

-keep class io.github.syedtahseen.geohook.xposed.** {*;}
-dontwarn io.github.libxposed.api.**
-dontwarn io.github.libxposed.annotation.**

-repackageclasses
-allowaccessmodification
-overloadaggressively
