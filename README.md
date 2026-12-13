# CookClinic

Cliente Android ligero para [CookCLI](https://github.com/cooklang/cookcli), escrito en Kotlin y Jetpack Compose, con Material 3, colores dinámicos Material You (Android 12+) y modo oscuro. Android 8.0 o posterior.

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

- Colección con fotos, títulos, descripciones y etiquetas; búsqueda local sin peticiones por cada pulsación.
- Ingredientes con cantidades agregadas por CookCLI y casillas para marcar mientras cocinas.
- Preparación por secciones, pasos numerados, notas, utensilios y metadatos.
- Dirección del servidor persistente; botón para actualizar y mensajes de error con reintento.
- Rejilla y listas perezosas, imágenes solo para las tarjetas visibles, caché de Coil y hasta cuatro solicitudes API simultáneas. Las peticiones se cancelan al abandonar la pantalla o cambiar de servidor.

Las recetas sin foto muestran un icono. Para fotos locales, coloca `Nombre de receta.jpg` junto a `Nombre de receta.cook`; también se admiten las imágenes que resuelva CookCLI desde metadatos. Esta primera versión es de lectura y requiere conexión; no incluye edición, sincronización sin conexión ni menús `.menu`.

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
