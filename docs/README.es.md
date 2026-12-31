# CAUCE · Finanzas personales

[English](../README.md) · [Arquitectura y pruebas](engineering.md)

CAUCE permite importar extractos y consultar ingresos, gastos y ahorro desde Android y desde una aplicación web instalable en el iPhone. El procesamiento se realiza en el dispositivo.

## Cuentas compartidas · 0.5.2

Desde **Inicio** puedes elegir todas tus cuentas personales, una de ellas, un espacio compartido o una tarjeta de ese espacio. El saldo personal excluye el dinero compartido. El selector está disponible también en Actividad, Análisis, Categorías y Planificación.

Cada espacio conserva sus categorías, subcategorías, iconos, presupuestos y cuotas recurrentes. El administrador aprueba cada solicitud de acceso. Los editores pueden modificar los datos compartidos y los lectores pueden consultarlos. Los viajes y el ahorro permanecen en la parte personal.

Si aportas 100 € desde una cuenta personal vinculada, verás un gasto personal y una entrada en el espacio. Cuando otra persona pague una compra desde ese espacio, tu saldo personal se mantendrá igual.

Esta edición pública arranca sin servidor configurado. Para probar la sincronización entre dispositivos, sigue la [guía del servidor](../server/README.md). El contenido del espacio se cifra en el dispositivo y el servidor gestiona los permisos y las revisiones. El resumen de Inicio muestra el último saldo sincronizado.

## El problema de las recargas

Cuando pasas 90 € de tu cuenta a una tarjeta prepago, la cuenta registra −90 € y la tarjeta recibe +90 €. Si lo contabilizas como gasto y como ingreso, inflas las dos cifras. CAUCE conserva ambos apuntes para calcular los saldos y busca una pareja entre las recargas identificadas. Admite hasta cuatro días de diferencia y utiliza cada fila una sola vez.

## Cómo probarlo

1. Desde la raíz del proyecto ejecuta `python -m http.server 8000 --bind 127.0.0.1 --directory web` y abre [la aplicación local](http://127.0.0.1:8000/). Para Android, abre `android/` en Android Studio con JDK 17 y SDK 35.
2. Elige español en el acceso. Crea una cuenta bancaria y una tarjeta prepago con saldo inicial cero. Indica un ahorro previo de 1.000 €.
3. En **+ → Importar extractos**, selecciona el CSV de cuenta y el PDF de tarjeta de [ejemplos](../android/ejemplos/). Asigna el destino de cada archivo y confirma la vista previa.
4. Filtra por diciembre de 2026 y todas las cuentas. Verás ocho operaciones, una recarga emparejada y un Bizum pendiente. Los gastos suman 67,50 €, el disponible es de 1.282,50 € y el ahorro total alcanza 1.250 €.
5. Prueba los dos XLSX del mismo directorio. La vista previa detectará ocho duplicados. Cambia el idioma en **Más → Idioma** y comprueba que las cifras se mantienen.

## Qué tecnología utiliza

| Componente | Implementación |
| --- | --- |
| Android | Java, WebView, Android Keystore y PDFBox |
| iPhone | Aplicación web progresiva, IndexedDB, Web Crypto y service worker |
| Clasificación | Reglas, comparación de términos y fragmentos, correcciones guardadas |
| Sincronización opcional | Cloudflare Workers y Durable Objects con SQLite |
| Análisis | JavaScript, CSS y SVG |
| Idiomas | Diccionarios locales y formatos regionales para once idiomas |

Para usarla en iPhone, publica solo el contenido de `web/` en un alojamiento HTTPS. Abre la dirección en Safari y añade la aplicación a la pantalla de inicio. Tras la primera carga completa puede funcionar sin conexión.

## Límites y datos

La edición de demostración parte de la versión 0.5.2. Incluye únicamente extractos ficticios y parte de un perfil vacío. Los lectores trabajan con euros y necesitan PDF con texto seleccionable. Los conceptos bancarios reconocidos están orientados principalmente a España.

El historial depende del dispositivo y, en la web, del origen de la aplicación. Conserva una copia cifrada `.cauce` fuera del móvil y comprueba que puedes restaurarla. Un Excel exportado contiene los movimientos sin cifrar. Para comunicar incidencias, utiliza exclusivamente archivos ficticios.
