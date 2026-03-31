# Keep all CovertMode application classes.
-keep class com.covertmode.** { *; }
-keepclassmembers class com.covertmode.** { *; }

# Keep services so they are not stripped during shrinking.
-keep class com.covertmode.TrackingService { *; }
-keep class com.covertmode.CovertModeService { *; }

# Keep all BroadcastReceivers (referenced in AndroidManifest).
-keep class com.covertmode.BootReceiver { *; }
-keep class com.covertmode.ShutdownInterceptReceiver { *; }

# Keep enum classes (Tier) intact.
-keepclassmembers enum com.covertmode.** {
    public static **[] values();
    public static ** valueOf(java.lang.String);
}

# OkHttp / Okio – suppress warnings for internal APIs.
-dontwarn okhttp3.internal.**
-dontwarn okio.**

# Suppress warnings for javax.annotation used by OkHttp.
-dontwarn javax.annotation.**
