<p align="center"><img src="docs/icon.png" width="120" alt=""></p>
<h1 align="center">Contraluz</h1>
<p align="center">Editor de fotos para Android: libre, sin anuncios, sin cuentas y sin suscripciones.</p>

*Contraluz*: la luz que llega desde atrás y dibuja la silueta de lo que tiene delante.

## Qué hace

- **Luz y color**: exposición, luces, sombras, curvas por canal, mezclador de 8 colores, gradación por zonas y blanco y negro.
- **Efectos y detalle**: textura, claridad, neblina, resplandor, viñeta, grano, enfoque y reducción de ruido.
- **Presets**: 30 incluidos, con intensidad regulable, y los que tú guardes.
- **Máscaras**: sujeto, fondo, cielo, pincel, degradados y rangos de luz o de color, cada una con sus propios ajustes de luz, color, efectos, detalle y óptica.
  - Combínalas: a una máscara se le resta, se le suma o se le cruza otra, por ejemplo el cielo menos el sujeto.
  - El cielo azul se separa también entre hojas y ramas, aunque estén algo desenfocadas.
  - Expande, contrae o suaviza el borde de lo que se detectó.
  - El pincel tiene tamaño, difuminado y opacidad, y se ve sobre la foto mientras lo ajustas. Con un lápiz que mide la presión, presionar más hace el trazo más grueso.
- **Historial**: cada cambio queda en una lista con su miniatura. Guarda puntos con nombre y vuelve a ellos cuando quieras, aunque cierres la foto.
- **Desenfoque**: la IA del teléfono mide a qué distancia está cada cosa y desenfoca de forma gradual, como un lente real.
  - Elige qué queda nítido sobre un gráfico de cerca a lejos, tocando la foto o dejando que detecte a la persona.
  - Cinco formas de lente para las luces del fondo: círculo, burbuja, cinco hojas, aro y óvalo.
- **Luz por profundidad**: aclara u oscurece por separado el primer plano y el fondo.
- **Encuadre**: proporciones, enderezado y perspectiva.
- **Corregir**: parches que igualan el color y la textura de alrededor.
- **IA opcional**, con tu propia clave de [OpenRouter](https://openrouter.ai):
  - Pide un cambio con palabras y se aplica solo en la zona que corresponde. También puedes pintarla o rodearla con el dedo o un lápiz.
  - Acompaña el pedido con imágenes de referencia, con la foto original o con flechas y bocetos dibujados sobre la foto.
  - Cada cambio es una capa: se oculta, se atenúa, se retoca su borde o se elimina.
  - Compara hasta cuatro modelos a la vez y quédate con el mejor resultado.
  - Escribe qué quieres seleccionar, como «la blusa» o «las plantas», y se crea la máscara.
  - Describe un estilo y se ajustan los controles por ti.

Las ediciones nunca tocan la foto original y se pueden deshacer. La detección de sujeto, profundidad y cielo corre en el teléfono, sin conexión, igual que el trazado del contorno de lo que seleccionas con palabras. Solo se envía a internet una copia reducida de la foto, junto con las imágenes que adjuntes, cuando usas las funciones de OpenRouter. Aparte de eso, la app solo consulta en GitHub si hay una versión nueva.

## Instalar

Desde el teléfono, [descarga la última versión](../../releases/latest/download/contraluz.apk) y ábrela. La primera vez, Android pide permiso para instalar apps desde el navegador. Todas las versiones están en [Releases](../../releases).

Cuando hay una versión nueva, la app la muestra en la galería con sus novedades. En Ajustes puedes activar además una notificación.

Requiere Android 10 o posterior y un procesador ARM de 64 bits. Funciona en cualquier marca; se recomienda gama media o alta con 6 GB de memoria o más. La resolución de trabajo se ajusta sola a cada teléfono.

## Compilar

Necesitas JDK 17 o posterior, el SDK de Android 36 y Python 3.

```sh
pip install onnx numpy
python3 tools/prepare_models.py   # descarga los modelos de IA (una sola vez)
./gradlew assembleDebug
```

Para firmar una versión final define `CONTRALUZ_KEYSTORE` y `CONTRALUZ_KEYSTORE_PASSWORD` y ejecuta `./gradlew assembleRelease`. El icono se genera con `python3 tools/make_icon.py`.

## Publicar versiones

Cada fusión a `main` que cambia la app publica una versión nueva en unos minutos: `.github/workflows/release.yml` corre las pruebas, firma el APK y crea el release con los títulos de las PR incluidas como novedades.

- El número sube solo (0.5.0, 0.5.1, 0.5.2…). Para un cambio grande, sube `contraluz.version` en `gradle.properties` dentro de la PR.
- Los cambios que solo tocan documentación no publican nada. Para omitir otra fusión, incluye `[skip ci]` en su mensaje.
- Necesita los secretos `CONTRALUZ_KEYSTORE_BASE64` y `CONTRALUZ_KEYSTORE_PASSWORD`. Las PR de otras personas no tienen acceso a ellos.

## Cómo está hecho

| Carpeta | Contenido |
| --- | --- |
| `model/` | Ajustes, presets y curvas. `Edit` es inmutable y describe todo lo que se le hizo a una foto. |
| `render/` | Motor en OpenGL ES 3. Un solo shader revela la foto en pantalla y al exportar. |
| `ai/` | Análisis de escena con ONNX Runtime, cliente de OpenRouter y ajuste de lo generado a la foto. La lista de modelos recomendados está en `assets/models.json`. |
| `ui/` | Interfaz en Jetpack Compose. |

## Licencia

[MIT](LICENSE). Los componentes de terceros se listan en [NOTICE.md](NOTICE.md).
