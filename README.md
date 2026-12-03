# 🌍 Antípodas

Prueba de concepto de una app Android con un solo botón: te localiza y te muestra **qué hay justo al otro lado del mundo**, es decir, tu antípoda.

![Captura de la app](captura.png)


## 📲 Descargar

**[⬇️ Descargar el APK (última versión)](https://github.com/pastman/Antipodas/releases/latest/download/Antipodas.apk)**

Cada cambio en `main` compila el APK automáticamente con GitHub Actions y reemplaza la release `latest`.

### Instalación

1. Descarga el APK desde el enlace de arriba, en tu móvil Android.
2. Ábrelo. Android te pedirá permitir la instalación desde ese origen (navegador o gestor de archivos).
3. Instala y concede el permiso de ubicación al pulsar el botón.

> ⚠️ Es un APK de **depuración**, fuera de Google Play. Va firmado con una clave de depuración distinta en cada compilación, así que para instalar una versión más nueva tendrás que **desinstalar la anterior** primero.

## ✨ Qué hace

- **Localiza** tu posición y calcula el **antípoda** (el punto opuesto de la Tierra).
- Muestra ambos puntos, **A** (tú) y **B** (el opuesto), en un mapa del mundo con zoom limitado, con el **ecuador** y el **meridiano de Greenwich** como guías.
- Indica el **lugar** de cada punto (o si es probablemente océano).
- Para cada punto: **hora local**, **estación del año** y **temperatura actual**.
- Calcula la **distancia por la superficie** (círculo máximo) y la **distancia atravesando la Tierra** (línea recta). Para dos puntos exactamente opuestos son unos 20.015 km y 12.742 km.

## 🧮 Cómo funciona

- **Antípoda:** latitud con signo cambiado y longitud desplazada 180°.
- **Distancia por la superficie:** fórmula de haversine con radio terrestre medio de 6.371 km.
- **Distancia atravesando la Tierra:** cuerda entre ambos puntos, `2R · sin(d / 2R)`.
- **Estación del año:** se calcula con el mes en la zona horaria de cada punto y el hemisferio. Cerca del ecuador (menos de 15° de latitud) se indica "Trópico".
- **Nombre del lugar:** `Geocoder` de Android. Si no devuelve nada, se asume océano.

## 🛠️ Tecnología

- [Kotlin](https://kotlinlang.org/) y [Jetpack Compose](https://developer.android.com/jetpack/compose)
- [osmdroid](https://github.com/osmdroid/osmdroid) para el mapa, con teselas de [OpenStreetMap](https://www.openstreetmap.org/)
- Google Play Services Location (`FusedLocationProvider`)
- [Open-Meteo](https://open-meteo.com/) para zona horaria y temperatura, sin API key
- GitHub Actions para compilar y publicar el APK

## 🧱 Compilar desde el código

**Con Android Studio:** abre la carpeta del proyecto y ejecuta la app en un dispositivo o emulador. Necesitas JDK 17.

**Por línea de comandos** (con Gradle 8.9 y el SDK de Android instalados):

```bash
gradle assembleDebug
```

El APK queda en `app/build/outputs/apk/debug/app-debug.apk`.

## 🤝 Contribuir

Las ideas y mejoras son bienvenidas. Haz un *fork*, crea tu rama y abre un *pull request*. Yo lo reviso antes de fusionarlo.

## 📝 Notas

- La app necesita conexión a internet para el mapa, la hora y la temperatura.
- La temperatura de puntos en mitad del océano procede de datos de modelo meteorológico, no de una estación real.
- Las teselas de OpenStreetMap se sirven desde sus servidores públicos, pensados para un uso moderado. Si la app creciera, habría que usar un proveedor de teselas propio.

## 🙏 Créditos y atribuciones

- Datos del mapa © [colaboradores de OpenStreetMap](https://www.openstreetmap.org/copyright).
- Datos meteorológicos por [Open-Meteo.com](https://open-meteo.com/).
- Desarrollada de forma iterativa con ayuda de IA (Claude).
