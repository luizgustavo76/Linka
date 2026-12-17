# Otimização agressiva de bytecode (R8 / ProGuard)
-optimizationpasses 5
-allowaccessmodification
-repackageclasses 'o'
-mergeinterfacesaggressively

# Mantém suporte v4 sem gerar warnings desnecessários
-keep class android.support.v4.** { *; }
-dontwarn android.support.v4.**
-dontwarn org.conscrypt.**

# Mantém métodos onClick declarados em XML (android:onClick="...")
-keepclassmembers class * extends android.app.Activity {
    public void *(android.view.View);
}

# Mantém construtores de Views customizadas usadas em XML (ex: ChatBubbleView)
-keepclassmembers class * extends android.view.View {
    public <init>(android.content.Context);
    public <init>(android.content.Context, android.util.AttributeSet);
    public <init>(android.content.Context, android.util.AttributeSet, int);
}

# Evita que R8 remova ou renomeie campos de modelos/JSON se houver reflexão
-keepclassmembers class com.LinkaProject.linkaLite.** {
    <fields>;
}