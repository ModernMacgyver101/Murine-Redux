# Kanged from Lawnchair

# Optimization options.
-allowaccessmodification
##-dontoptimize
-dontpreverify
-dontusemixedcaseclassnames
-dontskipnonpubliclibraryclasses
-verbose
-keepattributes InnerClasses, EnclosingMethod, *Annotation*, Signature, SourceFile, LineNumberTable

# Remove some Kotlin overhead
-processkotlinnullchecks remove

-assumenosideeffects class android.util.Log {
    public static int v(...);
    public static int d(...);
}

# Common rules.
##-keep class com.android.** { *; }
-keep class android.window.** { *; }
-keep class android.view.** { *; }

-keepclasseswithmembernames class * {
    native <methods>;
}
-keepclassmembers enum * {
    public static **[] values();
    public static ** valueOf(java.lang.String);
}
-keepclassmembers class * implements android.os.Parcelable {
  public static final ** CREATOR;
}

# Keep android:onClick methods referenced from XML layouts
-keepclassmembers class com.android.launcher3.dragndrop.AddItemActivity {
    public void onCancelClick(android.view.View);
    public void onPlaceAutomaticallyClick(android.view.View);
}
-keepclassmembers class com.android.launcher3.secondarydisplay.SecondaryDisplayLauncher {
    public void onAppsButtonClicked(android.view.View);
}
## BROADER RULE:
##-keepclassmembers class * extends android.app.Activity {
##    public void *(android.view.View);
##}

# Lawnchair specific rules.
#-keep class app.lawnchair.LawnchairProto$* { *; }
#-keep class app.lawnchair.LawnchairApp { *; }
#-keep class app.lawnchair.LawnchairLauncher { *; }
#-keep class app.lawnchair.compatlib.** { *; }

-keep,allowshrinking,allowoptimization class com.google.protobuf.Timestamp { *; }
-keepclassmembers class * extends com.google.protobuf.GeneratedMessageLite { <fields>; }

# Keep allowlisted SettingsActivity fragments by exact name for FragmentFactory & ALLOWED_FRAGMENTS
-keep class app.murinelauncher.settings.Settings*Fragment {
    public <init>();
}
-keep class com.android.launcher3.settings.NotificationDotsPreference$NotificationAccessConfirmation {
    public <init>();
}

# Keep custom Preference subclasses inflated via reflection from res/xml/murine_prefs_*.xml
-keep class app.murinelauncher.widget.** extends androidx.preference.Preference {
    public <init>(android.content.Context, android.util.AttributeSet);
    public <init>(android.content.Context, android.util.AttributeSet, int);
    public <init>(android.content.Context, android.util.AttributeSet, int, int);
}
-keep class com.android.settingslib.widget.** extends androidx.preference.Preference {
    public <init>(android.content.Context, android.util.AttributeSet);
    public <init>(android.content.Context, android.util.AttributeSet, int);
    public <init>(android.content.Context, android.util.AttributeSet, int, int);
}

# Optional OEM window extensions / sidecar APIs checked reflectively by androidx.window,
# and hidden ART/libcore classes referenced by compile-only framework stubs.
-dontwarn androidx.window.extensions.**
-dontwarn androidx.window.sidecar.**
-dontwarn dalvik.system.CloseGuard
-dontwarn libcore.util.NativeAllocationRegistry


