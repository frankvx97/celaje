# Prueba de viabilidad en iOS

Comprueba, sin tocar la app de Android, si su código sirve en un iPhone. No se fusiona a `main`.

- `build.gradle.kts` compila los archivos reales de `app/src/main/kotlin` (modelo de edición, máscaras, motor de revelado, tema y controles).
- `src/iosMain/kotlin/sustitutos` cubre lo poco de Android y Java que esos archivos usan: OpenGL, mapas de bits y búferes.
- `correr.sh` arma la app, la abre en un simulador y deja capturas y medidas en `salida/`. Necesita un Mac con Xcode:

  ```sh
  ./gradlew -p prueba-ios linkReleaseExecutableIosSimulatorArm64 && prueba-ios/correr.sh
  ```
