# Release shrinking (R8). Hilt, Room, Compose and Tink ship their own rules.

# Paho loads its network modules (tcp://, ssl://) through ServiceLoader and reflection.
-keep class org.eclipse.paho.client.mqttv3.** { *; }
-keepnames class org.eclipse.paho.client.mqttv3.** { *; }
-dontwarn org.eclipse.paho.client.mqttv3.**

# Tink (used by security-crypto) references optional annotation and HTTP classes.
-dontwarn com.google.errorprone.annotations.**
-dontwarn javax.annotation.**
-dontwarn com.google.api.client.http.**
-dontwarn org.joda.time.**

# Enum names are persisted (events, rack state) and parsed with valueOf().
-keepclassmembers enum com.example.smartdryingrack.** { *; }
