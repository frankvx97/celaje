<p align="center"><img src="docs/icon.png" width="120" alt=""></p>
<h1 align="center">Contraluz</h1>
<p align="center">Editor de fotos para Android y iPhone. Gratis, sin anuncios, sin cuentas y sin suscripciones.</p>
<p align="center"><a href="README.md">English</a> · <b>Español</b></p>

*Contraluz*: la luz que llega desde atrás y dibuja la silueta de lo que tiene delante.

## Instálala

### En Android

1. Desde el teléfono, [descarga la última versión](../../releases/latest/download/contraluz.apk) y abre el archivo.
2. La primera vez, Android pide permiso para instalar apps desde el navegador. Acéptalo.
3. Abre Contraluz. Una guía breve te muestra qué puedes hacer.

Necesitas Android 10 o posterior y un procesador ARM de 64 bits. Funciona en cualquier marca; se recomienda un teléfono de gama media o alta con 6 GB de memoria o más. La app está en español e inglés: sigue el idioma del teléfono y puedes cambiarlo en Ajustes.

### En un iPhone

Contraluz no está en la App Store. Se instala con tu propia cuenta de Apple, gratis:

1. Instala [AltStore Classic](https://altstore.io) siguiendo su guía. Necesitas una computadora la primera vez.
2. Desde el iPhone, [descarga contraluz.ipa](../../releases/latest/download/contraluz.ipa) y ábrela con AltStore.

Con una cuenta gratuita, Apple pide renovar la app cada 7 días. AltStore lo hace solo cuando el iPhone y la computadora están en la misma red, y tus ediciones se conservan. Necesitas iOS 16 o posterior. Hasta ahora solo la hemos probado en el simulador, no en un iPhone real: si algo falla, cuéntanoslo.

Cuando hay una versión nueva, la app te avisa en la galería y te cuenta qué cambió.

## Qué puedes hacer

**Sin clave ni cuenta, y sin conexión:**

- **Luz y color**: exposición, luces, sombras, curvas, mezclador de 8 colores, gradación y blanco y negro.
- **Presets**: 30 incluidos, con intensidad regulable, y los que tú guardes.
- **Efectos y detalle**: textura, claridad, neblina, resplandor, viñeta, grano, enfoque y reducción de ruido.
- **Máscaras**: ajusta solo el sujeto, el fondo, el cielo, un rango de luz o de color, o lo que pintes.
  - Combínalas, por ejemplo el cielo menos el sujeto.
  - El cielo azul se separa también entre hojas y ramas. Puedes expandir, contraer o suavizar el borde de lo que se detectó.
  - El pincel tiene tamaño, difuminado y opacidad. Con un lápiz que mide la presión, presionar más hace el trazo más grueso.
- **Desenfoque**: el teléfono mide a qué distancia está cada cosa y desenfoca de forma gradual, como un lente real. Elige qué queda nítido y una de cinco formas de lente para las luces del fondo.
- **Luz por profundidad**: aclara u oscurece por separado el primer plano y el fondo.
- **Encuadre y correcciones**: proporciones, enderezado, perspectiva y borrado de manchas o cables.
- **Historial**: cada cambio queda en una lista. Guarda puntos con nombre y vuelve a ellos cuando quieras.

**Con tu propia clave de OpenRouter:**

- **Pide cambios con tus palabras**, como «quita a las personas del fondo». La app busca la zona, o la pintas tú.
- **Agrega imágenes de referencia**, o dibuja flechas y bocetos sobre la foto para explicar lo que quieres.
- **Describe un estilo** y los controles se mueven por ti.
- **Selecciona con palabras**: escribe «la blusa» y se crea su máscara.
- **Compara hasta cuatro modelos** a la vez y quédate con el mejor resultado.

Cada cambio de IA es una capa que puedes ocultar, atenuar, refinar o eliminar. Tu foto original nunca se toca.

## Por qué usas tu propia clave

El color, la luz, el recorte, las máscaras y todo lo de la primera lista funcionan en tu teléfono y no cuestan nada. Generar imágenes con IA en línea es distinto: cada pedido tiene un precio. Contraluz es un proyecto gratuito, así que en vez de cobrar una suscripción o limitar la app, te deja conectar tu propia clave. Eso significa que:

- **Tú eliges el modelo.** Con una sola clave tienes modelos de Google, OpenAI, Microsoft, Black Forest Labs y otros, y puedes cambiar en cada edición.
- **Pagas solo lo que usas**, directo a OpenRouter. Contraluz no agrega ningún cobro.
- **La clave es tuya.** Se guarda cifrada en tu teléfono y solo se usa para hablar con OpenRouter. Si ya tienes una clave de OpenRouter, te sirve.

Por ahora Contraluz solo funciona con claves de [OpenRouter](https://openrouter.ai). Sin una clave, las funciones de IA en línea quedan bloqueadas y el resto de la app funciona igual.

## Crea tu clave

1. Crea una cuenta en [openrouter.ai](https://openrouter.ai).
2. Agrega saldo en la [página de créditos](https://openrouter.ai/settings/credits). Con $5 tienes de sobra para empezar.
3. Entra a [Keys](https://openrouter.ai/settings/keys) y crea una clave. Puedes ponerle un límite de gasto, y es buena idea hacerlo.
4. Cópiala en ese momento, porque OpenRouter la muestra una sola vez.
5. En Contraluz, abre **Ajustes**, pégala en **Clave de API** y toca **Guardar**.

Cuídala como una contraseña: quien la tenga puede gastar tu saldo. Puedes borrarla desde OpenRouter cuando quieras.

### ¿Cuánto cuesta?

Estos estimados salen de nuestras pruebas con fotos reales en diciembre de 2026, con el modelo que viene elegido (Nano Banana 3). Están en dólares:

| Qué haces | Costo aproximado |
| --- | --- |
| Una edición con IA | $0.08 a $0.10 |
| 5 fotos, bien al primer intento | $0.50 |
| 5 fotos, con tres intentos cada una | $1.50 |
| Una edición comparando los cuatro modelos sugeridos | $0.25 |

Es decir, $5 alcanzan para unas 50 ediciones. OpenRouter suma [su propia comisión](https://openrouter.ai/docs/faq) al comprar saldo: una recarga de $5 con tarjeta salía en $5.80 cuando lo revisamos. Los precios cambian de vez en cuando. La app muestra un estimado al elegir el modelo y el costo real al terminar; los dos cuentan solo la imagen, y analizar la foto y tu pedido suma unos $0.02.

## Tus fotos y tu privacidad

- Tus fotos se quedan en el teléfono. Detectar el sujeto, el cielo y la profundidad también ocurre ahí.
- Solo cuando usas la IA en línea se envía a OpenRouter una copia reducida de la foto, o de la parte que editas, junto con las imágenes que adjuntes.
- Aparte de eso, la app solo consulta en GitHub si hay una versión nueva.

## ¿Ideas o problemas?

[Abre un issue](../../issues) y cuéntanos qué pasó, qué teléfono tienes y qué versión de la app usas. Si la app se cerró o va lenta, puedes adjuntar el informe de **Ajustes > Diagnóstico**, que nunca incluye tus fotos ni tu clave. Los issues de GitHub son públicos: no adjuntes fotos que no quieras que otros vean.

---

## Parte técnica

Contraluz es código abierto con licencia [MIT](LICENSE) y puedes hacer un fork. Por ahora no se aceptan pull requests de otras personas; las ideas y los reportes de fallos sí, como issues. Los componentes de terceros se listan en [NOTICE.md](NOTICE.md).

### Compilar

Necesitas JDK 17 o posterior, el SDK de Android 36 y Python 3.

```sh
pip install onnx numpy
python3 tools/prepare_models.py   # descarga los modelos de IA del teléfono (una sola vez)
./gradlew assembleDebug
```

Para firmar una versión final define `CONTRALUZ_KEYSTORE` y `CONTRALUZ_KEYSTORE_PASSWORD` y ejecuta `./gradlew assembleRelease`. El icono se genera con `python3 tools/make_icon.py`.

### iPhone

La app de iPhone sale del mismo código, con Kotlin Multiplatform. Para verla en el simulador hace falta un Mac con Xcode 16 o posterior: `bash tools/ios_simulator.sh`. El detalle está en [ios/README.md](ios/README.md) (en español).

### Publicar versiones

Cada fusión a `main` que cambia la app publica una versión nueva en unos minutos: `.github/workflows/release.yml` corre las pruebas, firma el APK y crea el release con los títulos de las PR incluidas como novedades.

- El número sube solo (0.5.0, 0.5.1, 0.5.2…). Para un cambio grande, sube `contraluz.version` en `gradle.properties` dentro de la PR.
- Los cambios que solo tocan documentación no publican nada. Para omitir otra fusión, incluye `[skip ci]` en su mensaje.
- Necesita los secretos `CONTRALUZ_KEYSTORE_BASE64` y `CONTRALUZ_KEYSTORE_PASSWORD`. Las PR de otras personas no tienen acceso a ellos.

### Cómo está hecho

| Carpeta | Contenido |
| --- | --- |
| `model/` | Ajustes, presets y curvas. `Edit` es inmutable y describe todo lo que se le hizo a una foto. |
| `render/` | Motor en OpenGL ES 3 (Metal en iOS). Un solo shader revela la foto en pantalla y al exportar. |
| `ai/` | Análisis de escena con ONNX Runtime, cliente de OpenRouter y ajuste de lo generado a la foto. La lista de modelos sugeridos está en `assets/models.json`. |
| `ui/` | Interfaz en Compose. |
| `res/values`, `res/values-es` | Los textos de la app, en inglés y español. |
