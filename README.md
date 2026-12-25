# Super Hub (base AI-Terminal)

Aplicativo Android com interface Jetpack Compose e núcleo de lógica em Rust.

## Build do APK no GitHub Actions

O workflow `Android APK` compila a interface Android e publica `app-debug.apk` como artifact da execução.

- Abra a aba **Actions**.
- Selecione **Android APK**.
- Abra a execução mais recente e baixe o artifact **super-hub-debug-apk**.

## Estado atual

- Interface Android Compose: protótipo de navegação Início, Local e NVIDIA.
- Perfil local sugerido a partir da RAM detectada.
- Núcleo Rust com cliente OpenAI-compatible e política de autorização.
- A ponte JNI entre Kotlin e Rust ainda não foi integrada; portanto, este APK inicial valida a interface e não representa ainda o agente completo funcionando de ponta a ponta.

## Build local

Requer JDK 17, Android SDK (API 35) e Gradle 8.9:

```bash
gradle -p android assembleDebug
```
