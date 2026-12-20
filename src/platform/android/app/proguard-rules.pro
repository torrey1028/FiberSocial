# R8 keep rules for the release build (issue BLD-G1).
# Manifest-referenced classes (activity, receivers, application) are kept by AGP; the
# libraries (kotlinx.serialization, WorkManager, Coil, Compose) ship consumer rules.
# Add a rule here only with the reason for it.

# Keep line numbers in crash stack traces; the mapping file de-obfuscates them.
-keepattributes SourceFile,LineNumberTable
-renamesourcefileattribute SourceFile

# Tink (used by the Keystore-backed token store and the old EncryptedSharedPreferences
# migration) references these compile-time-only annotations. They carry no runtime
# behaviour and are not on the classpath, so R8 may ignore them. Listed one by one on purpose.
-dontwarn com.google.errorprone.annotations.CanIgnoreReturnValue
-dontwarn com.google.errorprone.annotations.CheckReturnValue
-dontwarn com.google.errorprone.annotations.Immutable
-dontwarn com.google.errorprone.annotations.RestrictedApi
