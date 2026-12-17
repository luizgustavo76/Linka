# Otimização extrema de bytecode (R8 / ProGuard)
-optimizationpasses 7
-allowaccessmodification
-repackageclasses ''
-mergeinterfacesaggressively
-overloadaggressively

# Remove TODOS os logs de debug e suas strings do classes.dex final
-assumenosideeffects class android.util.Log {
    public static boolean isLoggable(java.lang.String, int);
    public static int v(...);
    public static int d(...);
    public static int i(...);
    public static int w(...);
    public static int e(...);
    public static int wtf(...);
}

# Mantém métodos onClick declarados em XML (android:onClick="...")
-keepclassmembers class * extends android.app.Activity {
    public void *(android.view.View);
}

# Mantém construtores de Views customizadas usadas em XML (SimpleDrawerLayout, GifImageView, etc.)
-keepclassmembers class * extends android.view.View {
    public <init>(android.content.Context);
    public <init>(android.content.Context, android.util.AttributeSet);
    public <init>(android.content.Context, android.util.AttributeSet, int);
}   
-repackageclasses ''
-allowaccessmodification
-optimizationpasses 5
-assumenosideeffects class android.util.Log {
    public static int v(...);
    public static int d(...);
    public static int i(...);
    public static int w(...);
}
