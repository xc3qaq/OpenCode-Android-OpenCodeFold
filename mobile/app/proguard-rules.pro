# Works around a native crash in JIT-compiled OkHttp hostname parsing by keeping the IDN table out of that method.
-keep,allowobfuscation class okhttp3.internal.idn.** { <fields>; <methods>; }

# Rune's native engine looks up bridge classes and native methods by name.
-keep class dev.rune.** { *; }
