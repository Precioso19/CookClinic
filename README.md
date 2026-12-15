# CookClinic

Cliente Android ligero para [CookCLI](https://github.com/cooklang/cookcli), escrito en Kotlin y Jetpack Compose, con Material 3, colores dinámicos Material You (Android 12+) y modo oscuro. Android 8.0 o posterior.

## Novedades de la versión 0.2.0

- Combina la búsqueda con carpetas y etiquetas. Desliza la fila de filtros para ver todas las opciones. «Receta al azar» elige entre los resultados visibles.
- Marca el corazón en Ingredientes para guardar favoritos. El móvil recuerda las últimas 20 recetas distintas por servidor. Los datos se guardan por ruta y no se envían a CookCLI.
- Si la receta indica un número entero positivo de raciones, usa − y + para pedir al servidor las cantidades ajustadas. Al volver a abrir la receta se recuperan las cantidades originales. El botón de compartir envía como texto los ingredientes y los pasos de la versión mostrada.
- «Empezar a cocinar» abre los pasos y notas en letra grande con progreso, fotos disponibles y controles de avance. Mantiene la pantalla encendida mientras el modo cocina está visible. Atrás regresa a la ficha.
- Los temporizadores Cooklang con duración concreta en segundos, minutos u horas (hasta 24 horas) abren la aplicación de reloj mediante Android. Confirma allí el inicio si el reloj lo solicita. Las duraciones ambiguas y los tiempos escritos solo como texto siguen siendo texto.

## Conectar tus recetas

1. En el ordenador que guarda tus archivos `.cook`, ejecuta:
   ```sh
   cook server /ruta/a/tus/recetas --host
   ```
2. Conecta el móvil a la misma red y abre **CookClinic → Conectar CookCLI**.
3. Introduce la dirección del ordenador, por ejemplo `http://192.168.1.50:9080`. En el emulador Android, el ordenador anfitrión es `http://10.0.2.2:9080`.

Se admiten HTTPS y prefijos como `https://recetas.example.com/cook/` cuando CookCLI usa `--url-prefix /cook`. Usa una dirección IP o configura el nombre de host permitido por CookCLI; un host no permitido devuelve HTTP 403. No hace falta habilitar CORS para esta app nativa.

La app consulta las recetas del servidor; no ejecuta CookCLI dentro del móvil. No requiere una cuenta para la API de lectura estándar. Un proxy externo que obligue a iniciar sesión no está soportado en esta versión. HTTP está habilitado para servidores en redes locales: úsalo solo en redes de confianza; para acceso remoto, usa HTTPS o tu VPN. La app no incluye analítica ni servicios de terceros: solo consulta tu servidor y las imágenes que indiquen tus recetas.

## Funciones

- Colección con fotos, títulos, descripciones y etiquetas; búsqueda local sin peticiones por cada pulsación, ignorando mayúsculas y acentos.
- Ingredientes con cantidades agregadas por CookCLI y casillas para marcar mientras cocinas.
- Preparación por secciones, pasos numerados, notas, utensilios y metadatos. Pestañas siempre accesibles, incluso en horizontal y con fuente grande; la descripción completa se encuentra en Información.
- Dirección del servidor persistente; conexión limitada a 12 segundos con estado visible, cancelación y reintento. Un error al actualizar conserva la colección que ya se había cargado del mismo servidor.
- Rejilla y listas perezosas, imágenes solo para las tarjetas visibles, caché de Coil y hasta cuatro solicitudes API simultáneas. Las peticiones se cancelan al abandonar la pantalla o cambiar de servidor.

Las recetas sin foto muestran un icono. Para fotos locales, coloca `Nombre de receta.jpg` junto a `Nombre de receta.cook`; también se admiten las imágenes que resuelva CookCLI desde metadatos. Esta versión es de lectura y requiere conexión; no incluye edición, sincronización sin conexión ni menús `.menu`.

## Compilar y descargar el APK

En **Actions → Android APK**, abre una ejecución correcta y descarga el artefacto **CookClinic-debug-apk**. Descomprime el ZIP e instala `app-debug.apk` en tu Android. El APK debug está firmado automáticamente para pruebas. GitHub requiere iniciar sesión para descargar artefactos y los conserva según la política del repositorio. Los builds de distintos entornos usan claves debug diferentes: para instalar uno sobre otro puede ser necesario desinstalar el anterior.

El workflow se ejecuta en cada push a `main` o `feat/**`, en pull requests y manualmente desde la rama predeterminada cuando se integre. Ejecuta pruebas, lint y compilación debug/release. También publica **CookClinic-release-unsigned**, optimizado con R8 y reducción de recursos, que debe firmarse con tu propia clave antes de distribuirlo. No se almacena ninguna clave privada en el repositorio.

Requisitos locales: JDK 17, SDK Android 35 y Build Tools 35.0.0. Android Studio puede instalarlos.

```sh
./gradlew testDebugUnitTest lintDebug assembleDebug assembleRelease
```

Salidas:

- `app/build/outputs/apk/debug/app-debug.apk`
- `app/build/outputs/apk/release/app-release-unsigned.apk`

## API y verificación

Implementación basada en CookCLI 0.42.0, revisión `2bdb328ccc049d3385b355ca3aed09c4d656748c`. Se usan `GET /api/recipes`, `GET /api/recipes/{path}` y `GET /api/recipe_image/{path}`. Los paths se codifican por segmentos y las imágenes respetan las rutas devueltas por el servidor. No se descargan todas las recetas al abrir la colección.

Las pruebas incluyen una respuesta capturada del servidor oficial CookCLI 0.42.0 con sus recetas de ejemplo y los ejemplos JSON de su documentación, resolución de referencias en pasos, cantidades, árboles con rutas antiguas absolutas, prefijos de despliegue, caché de miniaturas, errores HTTP y validación de direcciones. No se ha probado contra tu servidor personal; necesitarás introducir su dirección al abrir la app.

## Pruebas de regresión

- Conectar a un servidor inaccesible: debe aparecer el estado «Conectando», un botón para cancelar y, en un máximo de 12 segundos, un error con reintento. Durante la espera no se anuncia una colección de cero recetas.
- Volver a configurar el servidor válido: la colección debe recuperarse y no deben aparecer resultados de la conexión anterior.
- Abrir una receta en horizontal y con fuente grande: las pestañas deben seguir accesibles. Preparación abre directamente los pasos y los contenidos se pueden desplazar.
- Buscar `platano`, `plátano` o `PLÁTANO`: deben coincidir en títulos, descripciones y etiquetas.

Las pruebas de regresión usan tiempo virtual para las conexiones pendientes y Robolectric para renderizar pantallas Android en horizontal con fuente grande. Sus capturas se publican con los informes de Actions. La diferencia de conteos entre herramientas solo se puede investigar comparando `GET /api/recipes` con la misma URL, raíz y versión; no se presupone que otra herramienta consulte la misma colección.
