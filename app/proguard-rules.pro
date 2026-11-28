# Keep Shizuku UserService and its Context / no-arg constructors
-keep class com.shizu.power.shizuku.ShizukuShellService {
    public <init>(...);
}
-keepclassmembers class com.shizu.power.shizuku.ShizukuShellService {
    *;
}
-keep interface com.shizu.power.IShizuShellService { *; }
-keep class com.shizu.power.IShizuShellService$Stub { *; }
-keep class com.shizu.power.IShizuShellService$Stub$Proxy { *; }
