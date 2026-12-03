# ServiceLoader + scheme selection (CryptorProvider.forScheme / Scheme.valueOf)
-keepclassmembers class * implements org.cryptomator.cryptolib.api.CryptorProvider { *; }
-keep class org.cryptomator.cryptolib.v1.CryptorProviderImpl { *; }
-keep class org.cryptomator.cryptolib.v2.CryptorProviderImpl { *; }
-keep class org.cryptomator.cryptolib.api.CryptorProvider$Scheme { *; }

# VaultSession unlock path
-keep class org.cryptomator.cryptolib.common.MasterkeyFileAccess { *; }
-keep class org.cryptomator.cryptolib.common.DecryptingReadableByteChannel { *; }
-keep class org.cryptomator.cryptolib.common.EncryptingWritableByteChannel { *; }

# JWT kid decoding in VaultSession
-keep class com.google.common.io.BaseEncoding { *; }