# JNI: llm_jni.cpp's exported names are Java_org_jusapps_jusms_llm_LlamaNative_*.
-keep class org.jusapps.jusms.llm.LlamaNative { *; }

# Release builds drop verbose, debug and info logs: they can mention search
# words or timings, and nothing from a person's messages should reach logcat.
-assumenosideeffects class android.util.Log {
    public static int v(...);
    public static int d(...);
    public static int i(...);
}
