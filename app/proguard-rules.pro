# ==============================================================================
# R8 / ProGuard Hardening Rules — ABdict (Copyright (c) 2026 DFortto, GPLv3)
# ==============================================================================

# 1. Achatamento de pacotes internos ofuscados para dificultar engenharia reversa
-repackageclasses 'o'
-allowaccessmodification

# 2. Remoção completa de chamadas de depuração android.util.Log nas builds de release
-assumenosideeffects class android.util.Log {
    public static boolean isLoggable(java.lang.String, int);
    public static int v(...);
    public static int d(...);
    public static int i(...);
    public static int w(...);
    public static int e(...);
    public static int wtf(...);
}

# 3. Preservação do Room 3 (Database, Entidades, DAOs e projeções SQL/FTS5)
-keep class * extends androidx.room3.RoomDatabase { *; }
-keep @androidx.room3.Entity class * { *; }
-keep @androidx.room3.Dao class * { *; }
-keep class io.github.dfortto.abdict.data.local.model.** { *; }

# 4. Preservação do CoroutineWorker instanciado via reflexão pelo WorkManager
-keep class * extends androidx.work.CoroutineWorker {
    public <init>(android.content.Context, androidx.work.WorkerParameters);
}

# 5. Suprime avisos de codecs opcionais não empacotados do Apache Commons Compress
-dontwarn org.tukaani.xz.**
-dontwarn com.github.luben.zstd.**
-dontwarn org.brotli.dec.**
-dontwarn SevenZip.**
