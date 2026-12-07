# Xposed entry point descriptor is rewritten by R8 so the class name stays valid
# after obfuscation.
-adaptresourcefilecontents META-INF/xposed/java_init.list

-dontwarn io.github.libxposed.annotation.**

# The framework instantiates the entry point reflectively by name.
-keep,allowoptimization,allowobfuscation public class * extends io.github.libxposed.api.XposedModule {
    public <init>();
}
