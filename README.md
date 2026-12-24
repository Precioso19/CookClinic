# CookClinic

Cliente Android ligero para [CookCLI](https://github.com/cooklang/cookcli), escrito en Kotlin y Jetpack Compose, con Material 3, colores dinámicos Material You (Android 12+) y modo oscuro. Android 8.0 o posterior.

## Plan semanal · 0.7.0

Pulsa **Plan semanal** en el recetario. Usa las flechas para cambiar de semana o **Hoy** para volver al día actual. El calendario se guarda en el móvil por dirección de servidor. Puedes consultarlo y reorganizarlo sin conexión. Las recetas descargadas también se pueden abrir y programar sin red.

- **Organizar.** Hay cuatro huecos por día, con una receta en cada uno. El engranaje del plan permite cambiar los cuatro nombres para todas las semanas de ese servidor. Toca un hueco libre, el calendario de una tarjeta o **Planificar** en la ficha. Elige el día y las raciones. Las recetas sin un número entero de raciones se planifican con su cantidad original.
- **Elegir.** Busca por texto o filtra por favoritos, carpeta, etiqueta y duración máxima. El límite de tiempo excluye recetas sin duración conocida. **Sugerir al azar** elige entre las coincidencias. **Sin repetir** excluye de las sugerencias las recetas ya previstas esa semana. Puedes seguir eligiéndolas manualmente.
- **Mover y copiar.** Toca una comida para editarla, cambiarla de hueco o quitarla. **Copiar día** y **Copiar semana** respetan los destinos ocupados y dejan cada copia pendiente de compra. Mover conserva el estado del envío. Ninguna de estas acciones modifica la compra del servidor.
- **Cocinar.** En **Hoy** puedes desplegar las comidas, abrir la ficha o ir a **Cocinar**. Si las raciones difieren de las originales, la app pide el ajuste a CookCLI. Si no se puede confirmar, comprueba las cantidades en la ficha antes de empezar.

### Preparar la compra

1. Con CookCLI conectado, toca **Preparar compra** y elige los días. Puedes revisar lo previsto sin conexión.
2. Pulsa **Revisar comidas**. Se consultan la lista actual y las recetas. Las que ya figuran en Compras aparecen desmarcadas. Si has planificado la misma receta varias veces, cada comida seleccionada suma sus propias raciones. Elige los ingredientes opcionales de cada una.
3. **Enviar a Compras** añade las comidas seleccionadas una a una. Se requieren permisos de escritura en la lista. Al terminar, abre **Ver Compras**. El envío no sustituye la lista existente.
4. Si se pierde una respuesta, el lote se detiene. Las comidas confirmadas y las dudosas se excluyen de futuros envíos. Revisa la lista y abre la comida sin confirmar en el plan. Marca **Ya está en Compras** o **He comprobado que falta** y guarda. En este último caso puedes incluirla en un nuevo envío manual. Las siguientes comidas que no llegaron a enviarse siguen pendientes.

Los estados de envío son un registro local. Cambiar las raciones de una comida ya enviada no ajusta su entrada en Compras. Quitar una entrada del servidor tampoco borra ese registro local.

El plan es independiente de los archivos `.menu`. La [API de CookCLI revisada](https://github.com/cooklang/cookcli/tree/1324be9cc3e71642904f2c3f49341af2209ccad4/src/server/handlers) permite leer menús y editar planes existentes con permisos de edición y control de versión. CookClinic usa la API de compras para publicar únicamente las comidas confirmadas por el usuario.

## Ingredientes en la versión 0.6.1

En la ficha y el modo cocina, la cantidad pasa debajo del nombre cuando ambos no caben en la misma línea. La fila respeta el tamaño de letra de Android y puedes tocar el nombre o la cantidad para marcar el ingrediente.

## Modo cocina en la versión 0.6.0

- **Retomar una receta.** Pulsa **Empezar a cocinar** y avanza con los botones o desliza el paso hacia la izquierda. Desliza hacia la derecha para retroceder. Las notas también cuentan en el progreso.
- **Continuar o reiniciar.** Atrás conserva la posición en el móvil por servidor y ruta. Al volver a abrir la receta, comprueba las raciones antes de pulsar **Continuar**. Las cantidades vuelven a las originales al cerrar la ficha. **Volver al inicio** y **Terminar** borran la posición guardada.
- **Letra.** Usa **A−** y **A+** para ajustar el texto de las instrucciones. Todas las recetas comparten este tamaño y se respeta la escala de Android.
- **Ingredientes.** Consulta las cantidades actuales y marca ingredientes sin perder el paso. Las casillas se comparten con la ficha abierta y son independientes de Compras.
- **Fotos.** Toca la portada en la ficha o la foto de un paso para verla completa. Usa dos dedos para ampliar, arrastra para explorar o pulsa **Ampliar ×2**. Las fotos descargadas también funcionan sin conexión.

## Novedades de la versión 0.5.1

- **Raciones.** Si CookCLI está desconectado, los controles de cantidad quedan desactivados. Si se corta la conexión durante un ajuste, se conservan las últimas cantidades confirmadas para cocinar, compartir y calcular el factor de compras.
- **Recetario.** El cambio de vista está junto al contador. Pulsa **Filtros** para ver todas las opciones. Al plegarlas, el número del botón indica cuántas siguen activas. El orden y **Al azar** pasan a otra fila si falta espacio.
- **Reconexión.** Al volver desde otra aplicación con el recetario desconectado, CookClinic intenta conectarse una vez. Si hay una receta guardada abierta, espera hasta que vuelvas al recetario. Si cancelaste la conexión, pulsa **Actualizar recetas** para reintentar.
- **Compras.** Las marcas pendientes y los productos manuales se indican por separado. Si no se pudo confirmar el envío de una receta, comprueba la lista antes de repetirlo. La app no reenvía automáticamente esa receta.

## Recetario sin conexión

1. Con el servidor accesible, abre una receta y pulsa **Guardar sin conexión** en Ingredientes. La marca **Guardada** confirma que el móvil tiene una copia. Incluye las cantidades originales, pasos, notas, temporizadores y fotos disponibles, incluidas las de cada paso.
2. En **Ajustes → Sin conexión** puedes activar **Descargar favoritos de este servidor**. Se descargan los favoritos existentes y los nuevos. Desactivar la opción o quitar el corazón conserva las copias. Para borrar solo la copia del dispositivo, usa **Guardada · Quitar descarga**. Si la receta sigue siendo favorita y la descarga automática está activa, se recuperará al actualizar.
3. Pulsa **Filtros → Sin conexión** en la colección para mostrar únicamente las descargas. Se pueden consultar, compartir y cocinar sin red. Si falla la conexión al iniciar, la colección muestra las copias del servidor seleccionado. El ajuste de raciones y el envío de recetas a compras siguen requiriendo CookCLI.

La app revisa las descargas al conectar y al pulsar **Actualizar recetas**. Al iniciar reutiliza las fotos si la receta y las direcciones de imagen siguen iguales. Si solo sustituiste una foto sin cambiar su nombre, pulsa **Actualizar recetas**. Si falla una actualización se conserva la copia completa anterior. Las recetas retiradas del servidor se pueden borrar manualmente del móvil.

### Buscar y ordenar

La búsqueda habitual consulta títulos, descripciones y etiquetas. Activa **Filtros → Ingredientes** para buscar uno o varios términos, por ejemplo `leche harina`. Todos deben aparecer en los ingredientes. Las descargas se consultan localmente. Para otras recetas, la app usa `GET /api/search?q=…` y verifica los ingredientes de los resultados en grupos de tres. Las consultas por ingredientes se envían al servidor configurado salvo cuando se filtra por descargas o no hay conexión.

Usa el menú de orden para elegir **Nombre**, **Duración** o **Última consulta**. La duración usa el tiempo total o la suma de preparación y cocción. Las recetas sin duración conocida quedan al final. La vista **Recientes** muestra las últimas 20 visitas distintas. La app recuerda la vista de lista o cuadrícula y el orden.

### Ajustes

Desde el engranaje puedes cambiar de servidor, reconectar, elegir un tema, configurar la presentación y consultar la versión, el repositorio y las licencias. La caché temporal de imágenes admite 32, 64 o 128 MB. El valor inicial es 64 MB. Cambiar el límite o limpiar la caché conserva las recetas descargadas, las fotos guardadas explícitamente, las compras y los favoritos. Las descargas ocupan espacio adicional hasta que las retires.

## Compras sin conexión en la versión 0.4.0

Antes de salir de casa, abre el carrito con acceso a CookCLI y comprueba la hora de la última sincronización. La aplicación conserva una copia privada por dirección de servidor, incluido el prefijo de ruta.

- Abre el carrito incluso cuando falle la conexión al recetario. Puedes marcar, desmarcar, ocultar productos comprados y compartir lo que falta. Las casillas y los productos pendientes se conservan al cerrar la aplicación.
- Pulsa **+** para añadir un producto manual, por ejemplo `Detergente 2 l`. Mientras esté pendiente aparece en **En este móvil**. Cuando se envíe, CookCLI interpretará la cantidad y lo agrupará con los demás artículos. En **Productos manuales** puedes quitar una entrada del servidor con confirmación.
- Al añadir una receta que contenga ingredientes opcionales, elige cuáles comprar. Empiezan desmarcados y CookCLI ajusta sus cantidades a las raciones elegidas. Añadir o retirar recetas y quitar productos ya sincronizados requiere conexión.

### Sincronización y conflictos

La lista se actualiza al abrirla y al volver a primer plano. El móvil escucha eventos mientras la lista está visible y reintenta la conexión si se corta. Con cambios pendientes también programa un trabajo de Android con acceso a la red. Android decide cuándo ejecutarlo según la conectividad y el ahorro de batería. Tras reiniciar el teléfono, abre la aplicación para reactivar los reintentos. **Actualizar lista** permite intentarlo al momento.

El móvil envía únicamente los cambios pendientes. Para cada producto conserva la última marca local y respeta las marcas ajenas de los demás productos. Si el servidor eliminó un producto o cambió su cantidad, se conserva el estado del servidor y aparece un aviso. CookCLI identifica las marcas por nombre y no distingue dos productos con el mismo nombre.

Si se corta la comunicación durante un alta manual y la app desconoce el resultado, revisa la lista actualizada. Si el artículo ya llegó, elige **Descartar copia local**. Si falta, elige **Reenviar**. El servidor suma las cantidades cuando se repite un alta.

## Lista de compras compartida

1. Abre una receta, ajusta las raciones en **Ingredientes** y pulsa **Añadir a la lista de compras**. Se añade una entrada a la lista compartida del servidor. Si añades una receta dos veces, contará dos veces.
2. Abre el carrito desde la colección o la ficha. CookCLI suma cantidades compatibles, descuenta la despensa y agrupa por los pasillos de `aisle.conf`. Los productos sin pasillo aparecen en **Otros**. También se incluyen los artículos sueltos y las entradas de menús que ya estén en la lista.
3. Toca un producto para marcarlo o desmarcarlo en todos los clientes. Las casillas de la pestaña Ingredientes siguen siendo independientes. El botón de compartir abre el menú de Android con los productos pendientes agrupados por pasillo.
4. En **Ver recetas**, pulsa la cruz y confirma para retirar una entrada. La receta se conserva en tu colección.

Para guardar cambios en CookCLI se necesitan permisos de escritura. Al añadir una receta se incluyen las referencias a subrecetas. Si falla el envío de una receta, revisa la lista antes de repetirlo para evitar duplicados.

## Funciones de la versión 0.2.0

- Combina la búsqueda con carpetas y etiquetas. Abre **Filtros** para ver todas las opciones. «Al azar» elige entre los resultados visibles.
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

Las recetas sin foto muestran un icono. Para fotos locales, coloca `Nombre de receta.jpg` junto a `Nombre de receta.cook`. También se admiten las imágenes que resuelva CookCLI desde metadatos. Las fotos de más de 24 MiB se omiten en la descarga. La app solo modifica la lista de compras del servidor. No edita recetas ni permite navegar por archivos `.menu`.

## Compilar y descargar el APK

En **Actions → Android APK**, abre una ejecución de tipo **push** con el trabajo **sign** en verde. Descarga **CookClinic-release**, descomprime el ZIP e instala `CookClinic-release.apk`. GitHub requiere iniciar sesión para descargar estos archivos.

La primera vez que pases de debug a release, Android puede exigir desinstalar la versión anterior porque cambia la firma. Esto elimina los datos locales, incluidos favoritos y recientes. En adelante usa el APK release firmado con la misma clave y conserva una copia privada del archivo de claves y sus contraseñas.

El flujo compila y prueba los cambios en `main`, `feat/**` y las pull requests. **CookClinic-debug-apk** usa una clave temporal de pruebas y **CookClinic-release-unsigned** permite firmar por separado. La firma automática solo se ejecuta tras una compilación correcta en un push o ejecución manual de `main` o `feat/android-app` en este repositorio. Las pull requests omiten la firma de distribución.

El trabajo de firma usa los secretos de Actions `KEYSTORE_BASE64`, `KEYSTORE_PASSWORD`, `KEY_ALIAS` y `KEY_PASSWORD` en un entorno independiente. Verifica la firma y la alineación antes de publicar el archivo. Para comprobar que las actualizaciones mantienen el mismo firmante, compara la huella SHA-256 del certificado en el paso de verificación.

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

La lista usa `GET /api/shopping_list/items` y `extra_items` para leer la selección, `POST /api/shopping_list` para calcular cantidades y los endpoints `add`, `remove`, `add_items`, `remove_extra_item`, `check` y `uncheck` para guardar cambios. Sin cambios pendientes, los eventos que solo afectan a las casillas consultan `checked` sin recalcular los ingredientes.

## Pruebas de regresión

- Abrir la lista con conexión, activar el modo avión, marcar un producto y añadir otro a mano. Cerrar y abrir la app, comprobar los cambios pendientes y restaurar la red. Verificar en CookCLI que cada cambio llega una vez.
- Cambiar desde la web las cantidades de un artículo marcado sin conexión. Al sincronizar, comprobar que se conserva la nueva cantidad y aparece un aviso.

- Añadir una receta de dos raciones ajustada a tres y comprobar el factor 1,5 en la web de CookCLI. Volver al móvil y verificar que la receta solo se haya añadido una vez.
- Marcar un producto desde la web y comprobar que en el móvil se tacha y desaparece del texto compartido. Desmarcarlo en el móvil y verificarlo en la web.

- Conectar a un servidor inaccesible: debe aparecer el estado «Conectando», un botón para cancelar y, en un máximo de 12 segundos, un error con reintento. Durante la espera no se anuncia una colección de cero recetas.
- Volver a configurar el servidor válido: la colección debe recuperarse y no deben aparecer resultados de la conexión anterior.
- Abrir una descarga sin servidor y comprobar que se puede cocinar y compartir. Con conexión, pasar de dos a tres raciones, detener CookCLI e intentar pasar a cuatro. Verificar que siguen visibles tres raciones y las cantidades correspondientes.
- Con diez recetas recientes y la letra ampliada, verificar que se lee «Al azar · 10» y que todas las opciones de **Filtros** se alcanzan sin desplazamiento horizontal.
- Abrir una receta en horizontal y con fuente grande: las pestañas deben seguir accesibles. Preparación abre directamente los pasos y los contenidos se pueden desplazar.
- Buscar `platano`, `plátano` o `PLÁTANO`: deben coincidir en títulos, descripciones y etiquetas.

Las pruebas de regresión usan tiempo virtual para las conexiones pendientes y Robolectric para renderizar pantallas Android en horizontal con fuente grande. Sus capturas se publican con los informes de Actions. La diferencia de conteos entre herramientas solo se puede investigar comparando `GET /api/recipes` con la misma URL, raíz y versión; no se presupone que otra herramienta consulte la misma colección.
