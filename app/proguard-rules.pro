# Keep Xposed module entry point and callbacks
-keep class org.zero42.lsp.sm.xposed.SpoofModule {
    public <init>();
    public *;
}

-keep class org.zero42.lsp.sm.xposed.SignatureSpoofer { *; }
-keepclassmembers enum org.zero42.lsp.sm.config.SpoofMode { *; }

-dontwarn io.github.libxposed.**
-keep class io.github.libxposed.** { *; }
