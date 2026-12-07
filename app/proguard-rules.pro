# Xposed entry point descriptor is rewritten by R8 so the class name stays valid
# after obfuscation.
-adaptresourcefilecontents META-INF/xposed/java_init.list

-dontwarn io.github.libxposed.annotation.**

# androidx.window looks up the extension / sidecar APIs reflectively; on devices that
# ship them the classes come from the system, so they are legitimately absent here.
-dontwarn androidx.window.extensions.**
-dontwarn androidx.window.sidecar.**

# The framework instantiates the entry point reflectively by name, so keep both the
# class and its no-arg constructor (the name must stay stable for `java_init.list`).
-keep,allowoptimization public class * extends io.github.libxposed.api.XposedModule {
    public <init>();
}
