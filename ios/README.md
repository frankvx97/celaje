# Contraluz en iOS

La app de iPhone es la misma que la de Android: compila los archivos de `app/src/main/kotlin`, no una copia. Un cambio en un control, un ajuste, un texto o un shader llega a los dos teléfonos.

| Carpeta | Contenido |
| --- | --- |
| `../app/src/main/kotlin` | La app: modelo de edición, motor, IA e interfaz. La compilan los dos sistemas. |
| `../app/src/android/kotlin` | Lo que solo existe en Android. |
| `src/iosMain/kotlin/app/celaje` | Lo mismo que hay en `src/android`, para iOS: un archivo por cada uno, con las mismas funciones. |
| `src/iosMain/kotlin/base` | Las clases de Android y de Java que usa el código compartido (`Bitmap`, `File`, `Uri`…), hechas con lo que trae iOS. Solo tienen lo que hace falta. |
| `src/iosMain/kotlin/alias` | Lo que en Android no necesita importarse, para cada paquete. |
| `res` | Los pocos textos que en iOS dicen otra cosa. |
| `shaders` | Los shaders de Android traducidos a Metal por `tools/metal_shaders.py`. |
| `Contraluz` | La app de Xcode: el arranque en Swift, ONNX Runtime y el icono. |
| `src/pruebas`, `ContraluzUITests` | Las pruebas. `src/publicar` las reemplaza por nada en la versión que se publica. |

## Verla en el simulador

En un Mac con Xcode 16 o posterior y Java 17 o posterior:

```sh
bash tools/ios_simulator.sh
```

Xcode 27 no trae el compilador de Metal; se agrega una sola vez con `xcodebuild -downloadComponent MetalToolchain`. La ventana del simulador también cambió: ahora la abre Device Hub.

También se puede abrir `ios/Contraluz.xcodeproj` y pulsar Run.

## Instalarla en un iPhone

No hace falta la App Store ni una cuenta de pago. Con una cuenta gratuita, Apple deja instalar la app durante 7 días y después hay que renovarla; las ediciones se conservan.

- **Desde un Mac con Xcode**: abre el proyecto, elige tu equipo en Signing & Capabilities, conecta el iPhone y pulsa Run.
- **Sin Xcode**: baja `contraluz.ipa` del último release e instálala con [AltStore Classic](https://altstore.io), que también la renueva sola.

## Al cambiar algo

- Si el código compartido usa algo de Android que iOS no tiene, `./gradlew -p ios compileKotlinIosSimulatorArm64` falla. Funciona también en Linux y tarda menos de un minuto. Hay dos salidas: agregar esa función a `base`, si es pequeña, o llevarla a `src/android` y a su archivo gemelo de aquí.
- Si cambia un shader, corre `python3 tools/metal_shaders.py` y sube el resultado. Las pruebas avisan si falta.
- `bash tools/ios_tests.sh` corre todo en su propio simulador, «Contraluz CI», donde desinstala la app en cada corrida, y deja las capturas en `shots-ios/`. Las pruebas del motor son las mismas que en Android (`app/src/pruebas`), y `tools/parity.py` compara las fotos que revela cada sistema.

## Lo que es distinto a propósito

Las hojas, los diálogos, los menús, los campos de una línea, los interruptores, el selector de fotos y el menú de compartir son los de Apple. Los avisos breves aparecen arriba. Los atajos de Android que iOS no permite tienen su equivalente: en vez de instalar la actualización, la app abre la descarga de `contraluz.ipa`.
