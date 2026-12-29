# CLAUDE.md

This file provides guidance to Claude Code (claude.ai/code) when working with code in this repository.

Contraluz es un editor de fotos para Android e iOS en Kotlin y Compose. Los comentarios, los commits y las PR van en español. La interfaz está en español y en inglés.

## Comandos

```sh
pip install onnx numpy && python3 tools/prepare_models.py   # modelos de IA en assets/models; una vez por copia del repo
./gradlew assembleDebug
./gradlew testDebugUnitTest                                 # pruebas de la JVM (con Robolectric)
./gradlew testDebugUnitTest --tests '*MaskTest'             # una clase
./gradlew testDebugUnitTest --tests '*MaskTest.nombre*'     # una prueba
./gradlew assembleDebugAndroidTest                          # comprueba que compilan las pruebas del emulador
python3 tools/test_release.py                               # numeración y notas de los releases
./gradlew -p ios compileKotlinIosSimulatorArm64             # comprueba que lo compartido compila para iOS; también en Linux
python3 tools/metal_shaders.py                              # al cambiar un shader: lo traduce a Metal (glslang y spirv-cross)
bash tools/ios_simulator.sh                                 # abre la app en un simulador de iPhone (Mac con Xcode)
bash tools/ios_tests.sh                                     # pruebas de iOS en un simulador propio, con capturas en shots-ios/
```

Hace falta `ANDROID_HOME` o `local.properties` con el SDK 36. No hay linter configurado: el compilador es la única revisión estática.

`LiveTest` y `SceneTest` se omiten salvo que definas sus variables `CONTRALUZ_*`. `LiveTest` y `CONTRALUZ_SELECT` gastan crédito real de OpenRouter: no los actives sin permiso.

## Pruebas: primero en local

El job de emulador de GitHub tarda unos 13 minutos por empujón. En un Mac con Apple Silicon, lo mismo toma unos 5 (9 la primera vez). Por eso GitHub es la segunda comprobación, no el sitio donde se depura:

1. En cualquier máquina: `./gradlew testDebugUnitTest assembleDebugAndroidTest`. `EditorTest` abre los paneles reales sin emulador y deja capturas en `app/build/paneles/`: es lo más rápido para revisar la interfaz (la foto sale vacía porque no hay OpenGL).
2. Con emulador (acelerado; sin KVM ni Apple Silicon no es viable):

   ```sh
   ./gradlew assembleDebug assembleDebugAndroidTest assembleRelease -PemulatorRelease
   bash tools/emulator_tests.sh      # usa el emulador conectado y deja capturas en shots/
   ```

   En el Mac del proyecto todo eso está en `~/Library/Android/celaje-mac-tests.sh`: prepara los modelos, compila, arranca su propio emulador (Android 14, puerto 5580), corre las pruebas y lo apaga. Solo una corrida a la vez.
3. Si algo falla, repite solo eso mientras lo arreglas:

   ```sh
   adb shell am instrument -w -e class app.celaje.TourTest \
     app.celaje.debug.test/androidx.test.runner.AndroidJUnitRunner
   ```
4. Mira las capturas de `shots/` cuando cambie la interfaz: `TourTest` comprueba el recorrido, no el aspecto.
5. Empuja cuando lo anterior pase. Junta los arreglos en un solo empujón: cada uno cancela y reinicia el job.

`TourTest` (en español) y `tools/emulator_tests.sh` (en inglés) buscan los controles por su texto o su `contentDescription`; en iOS lo hace `ios/ContraluzUITests/TourTests.swift` (en español). Si cambias uno, actualízalos.

## Textos en dos idiomas

Ningún texto de la interfaz se escribe en el código. Agrégalo en `res/values/strings.xml` (inglés, también para los demás idiomas) y en `res/values-es/strings.xml`, y léelo con `str(R.string.…)`, que sirve dentro y fuera de Compose (`Texts.kt`). `TextsTest` falla si falta uno de los dos o si quedó español en el código, y `EnglishTest` recorre los paneles en inglés. La bitácora técnica (`Diary`, `Log`) sigue en español.

Las descripciones de los modelos recomendados van en los dos idiomas dentro de `assets/models.json`. Los nombres y grupos de los presets incluidos son parte del id que guardan las ediciones: se quedan en español en el código y se traducen al mostrarlos.

El README principal es el inglés; `README.es.md` dice lo mismo en español. Cambia los dos a la vez.

## Una app, dos sistemas

`app/src/main/kotlin` lo compilan Android y iOS: ahí va todo lo que se pueda. Lo que cada sistema hace a su manera está en `app/src/android/kotlin` y, con los mismos archivos, nombres y funciones, en `ios/src/iosMain/kotlin/app/celaje`. Si cambias uno, cambia su gemelo. Las clases de Android y Java que usa el código compartido tienen un sustituto pequeño en `ios/src/iosMain/kotlin/base`.

Hojas, diálogos, menús, campos, interruptores, selector de fotos y avisos se piden a `ui/Platform.kt`, nunca directo a Material: en iOS son los de Apple. Antes de dar por terminado un cambio en lo compartido, compila también para iOS. El detalle está en `ios/README.md`.

## Arquitectura

**`model/Edit` es toda la edición**: inmutable, serializable y relativa a la foto original, que nunca se toca. Deshacer, el historial, los puntos de restauración, los presets y el guardado manejan valores de `Edit`. Todo campo nuevo necesita un valor por omisión, o las ediciones guardadas dejan de abrir.

**Un solo shader revela en pantalla y al exportar.** `PhotoRenderer` pasa `Edit` a uniforms de `assets/shaders/develop.frag` y `common.glsl`. Los parámetros viven en `model/Params.kt`: los que también existen por máscara ocupan los primeros `LOCAL_SLOTS` lugares, y ese número tiene que coincidir en `Params.kt`, `common.glsl`, `develop.frag` y `blur_coc.frag`. Las máscaras combinadas se compilan a una lista de pasos (`MaskProgram`) que el shader ejecuta con una pila. El cielo lo separa `ai/SkyMatte`; su borde fino lo termina el shader con la foto a tamaño real, así que `EDGE_MAX`, `MAP_SIDE` y los pesos de `SKY_GUIDE` también tienen que coincidir en los dos lados.

**El desenfoque son tres pasadas** (`blur_coc.frag`, `blur_prepare.frag`, `blur_gather.frag`): cuánto se desenfoca cada punto según su distancia a la zona nítida, el color de lo que queda fuera de ella y la suma con la forma del lente. La distancia sale de `AiMaps.depth` (0 lejos, 1 cerca); si cambia el modelo que la calcula, sube la carpeta `maps-v*` de `Store`.

**`ui/EditorModel` es el dueño del estado del editor.** Un cambio pasa por `apply` (acción completa) o por `begin`/`change`/`commit` (un gesto continuo que cuenta como un solo paso del historial). Todo lo que toca la GPU se encola al hilo del `PhotoView`. El motor habla con ella solo por `render/Gl.kt`: OpenGL en Android, Metal en iOS. `ui/AiStudio` lleva la parte de IA y le entrega capas al modelo. Máscaras e IA (`Tool.alone`) ocupan todo el panel, sin la barra de herramientas, y se cierran con su X.

**El historial es `model/Timeline`**: los pasos, en cuál se está y los puntos con nombre. `Changes.describe` nombra cada paso a partir de lo que cambió entre dos `Edit`; un ajuste nuevo sale bien solo si está en `Params.all`. Se guarda en `filesDir/history`, fuera de `Edit`.

**La IA tiene dos mitades.** En el teléfono: sujeto, profundidad, cielo y contornos con ONNX Runtime (`SceneAnalyzer`, `Segmenter`). En la red, solo con la clave de la persona: `OpenRouter`. Una zona se edita así: `RegionEdit.frame` recorta la foto, el modelo devuelve la imagen, `Blend` la alinea e iguala el color, y queda una `Layer` con su máscara. Lo pintado es una guía para el modelo, no un borde exacto.

**Archivos de las capas.** Cada `Layer` apunta a su imagen y su máscara en `filesDir/layers`, y a un `.luz` si además cambia la luz de toda la foto (`render/Relight`): esa luz se aplica sobre los píxeles de lo que hay debajo, sin quitarles detalle; `Store.pruneLayers` borra los que nadie usa. Cualquier lugar nuevo que guarde un `Edit` debe contar en esa limpieza.

## Lo que no se debe cambiar

- `applicationId` y paquete `app.celaje`, los alias `celaje` (firma) y `celaje_api_key`, y el id de preset `Atardecer/Celaje`. La app se llamó Celaje: cambiarlos impediría actualizar o borraría datos de quien ya la usa.
- ONNX Runtime 1.28.0 con `mlas.disable_kleidiai=1` (`ai/Onnx.kt`): versiones anteriores cierran la app en algunos procesadores ARM con SME.
- Nada específico de una marca o un modelo de teléfono. Los límites por memoria y GPU están en `render/Device.kt`.

## Publicar

Fusionar a `main` publica un release firmado. El título de la PR es la novedad que se lee dentro de la app: escríbelo en español y para quien la usa. No subas `versionCode`; para un cambio grande, sube `contraluz.version` en `gradle.properties`.

Los textos de la app, el README y las PR cuentan qué hace Contraluz, sin compararla con otras apps. Las fotos y capturas personales, la clave de OpenRouter y la firma no entran al repo ni a los artefactos del CI.

## Diseño

Para trabajo de interfaz usa el skill `.claude/skills/mobile-app-ui-design`. En este editor la foto manda: los paneles son bajos, lo secundario se abre solo cuando se pide y ningún panel deja la foto en miniatura, tampoco con el teclado abierto.
