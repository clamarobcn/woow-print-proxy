# WooW Print Proxy

[![Tests](https://github.com/clamarobcn/woow-print-proxy/actions/workflows/tests.yml/badge.svg)](https://github.com/clamarobcn/woow-print-proxy/actions/workflows/tests.yml)
[![Build](https://github.com/clamarobcn/woow-print-proxy/actions/workflows/build.yml/badge.svg)](https://github.com/clamarobcn/woow-print-proxy/actions/workflows/build.yml)
[![Lint](https://github.com/clamarobcn/woow-print-proxy/actions/workflows/lint.yml/badge.svg)](https://github.com/clamarobcn/woow-print-proxy/actions/workflows/lint.yml)
![Versión](https://img.shields.io/badge/versi%C3%B3n-0.2.1-blue)
![Kotlin](https://img.shields.io/badge/Kotlin-2.2-7F52FF?logo=kotlin&logoColor=white)
![Android](https://img.shields.io/badge/Android-5.0%2B-3DDC84?logo=android&logoColor=white)
![Odoo](https://img.shields.io/badge/Odoo-19%20%7C%2020-714B67)
![Licencia](https://img.shields.io/badge/licencia-Apache--2.0-green)

App Android que permite a Odoo Point of Sale imprimir en la impresora térmica
del propio terminal. Odoo, abierto en Chrome, cree hablar con una impresora
ePOS; la app convierte cada ticket a ESC/POS y lo envía por USB, red,
Bluetooth, puerto serie o la impresora integrada de los terminales Sunmi.

```
Odoo POS en Chrome ──ePOS-Print XML──▶ WooW Print Proxy ──ESC/POS──▶ impresora
                   http://127.0.0.1:8080
```

No necesita ordenador, servidor ni caja IoT: todo ocurre dentro del terminal.
Proyecto independiente, compatible con Odoo y con el protocolo ePOS-Print de
Epson; sin relación con ninguna de las dos empresas.

<a href="https://play.google.com/store/apps/details?id=cat.woow.printproxy"><img
alt="Disponible en Google Play" height="80"
src="https://play.google.com/intl/en_us/badges/static/images/badges/es_badge_web_generic.png"></a>

## Instalación

Vídeo de 2 min 29 s, en inglés: configurar la app, añadir la impresora en Odoo
e imprimir un tique.

<a href="https://youtu.be/gz7dmdYZfic"><img
alt="Vídeo: configurar WooW Print Proxy y Odoo POS" width="640"
src="docs/img/video.jpg"></a>

1. Instálala desde
   [Google Play](https://play.google.com/store/apps/details?id=cat.woow.printproxy).
   Si el terminal no tiene Play Store, como muchos iMin, descarga la APK de la
   última [release](https://github.com/clamarobcn/woow-print-proxy/releases) en
   el terminal y ábrela: Android pedirá permitir la instalación de orígenes
   desconocidos. Las actualizaciones conservan la configuración.
2. Abre **WooW Print Proxy** y acepta el permiso de notificaciones.
3. En **Impresora → Elegir**, toca la tuya. Si es USB, marca «Usar siempre» en
   el aviso de Android. Si sale en «Dispositivos USB no reconocidos», también
   puedes elegirla.
4. Pulsa **Ticket de prueba**. Debe salir un tablero con un marco completo; si
   los bordes aparecen cortados, cambia el ancho de papel.
5. En **Optimización de batería**, pulsa **Abrir ajustes**, busca la app entre
   todas y elige «No optimizar». Algunos fabricantes piden además activar el
   inicio automático: ver [docs/terminales.md](docs/terminales.md).

> **Si tenías la 0.2.0 o una anterior («ePOS Proxy»)**, desinstálala antes. Desde
> la 0.2.1 es otra app para Android: no hereda los ajustes y las dos se
> disputarían el puerto 8080.
>
> Google Play y la APK de GitHub llevan firmas distintas: para pasar de una a
> otra también hay que desinstalar, y se pierde la configuración.

## Configuración en Odoo

1. Punto de venta → Configuración → Ajustes → Dispositivos conectados →
   Impresoras de recibos → crear una de tipo **ePOS**.
2. *Printer IP Address*: `127.0.0.1:8080`.
3. Marca *Use Local Network Access* y elige el ancho de papel.
4. Abre la sesión del TPV **en Chrome, en el mismo terminal**. Al imprimir por
   primera vez, Chrome pide permiso para acceder a la red local: acéptalo.

### Varios terminales con una impresora

Activa **Servir a otros terminales** en el que tiene la impresora y pon en Odoo
la dirección que muestra la app (por ejemplo `192.168.1.20:8080`).

> **Seguridad.** El protocolo no tiene contraseña: quien alcance el puerto puede
> imprimir y abrir el cajón. De serie solo se escucha en el propio terminal.
> Activa esta opción únicamente en redes de confianza, nunca en la Wi-Fi de
> clientes.

### HTTPS

Solo hace falta si no se puede usar *Local Network Access*. Al activarlo, la app
crea una autoridad de certificación propia del terminal:

1. Activa **HTTPS** y pulsa **Exportar certificado CA**.
2. Instálalo en Ajustes → Seguridad → Instalar certificado → Certificado de CA.
3. En Odoo usa `127.0.0.1:8043` y desmarca *Use Local Network Access*.

La CA solo es válida para `localhost` y direcciones privadas, y su clave no sale
del terminal. Al reinstalar la app se crea otra, que hay que exportar e instalar de nuevo.

## Si no imprime

| En «Últimas peticiones» | Causa probable |
|---|---|
| No aparece nada | Chrome bloquea la petición: revisa la dirección y el permiso de red local del sitio |
| `EX_BADPORT` | La impresora está apagada, desconectada, sin permiso USB o no elegida |
| `SchemaError` | Odoo ha enviado algo que la app no sabe convertir: abre una incidencia |
| `TooManyRequests` | Hay 100 trabajos esperando: revisa la impresora |

## Desarrollo

Hace falta JDK 17 o posterior y el SDK de Android 36.

```bash
./gradlew check                        # tests JVM, ktlint y Android Lint
./gradlew :app:assembleDebug           # APK de desarrollo
./gradlew :app:connectedDebugAndroidTest   # con un emulador o terminal conectado
```

| Módulo | Contenido |
|---|---|
| `epos-core` | ePOS-Print XML → ESC/POS. JVM puro, sin dependencias |
| `epos-server` | Servidor HTTP/HTTPS, rutas, cola de impresión y certificados. JVM puro |
| `printer-core` | USB, TCP, Bluetooth SPP y puerto serie |
| `printer-sunmi` | Impresora integrada con el SDK de Sunmi |
| `app` | Interfaz, servicio en primer plano y arranque |

Para probar sin impresora, con un emulador en marcha:

```bash
python3 scripts/fake-printer.py --host 127.0.0.1
```

En la app elige la impresora de red `10.0.2.2`, puerto 9100, y desde otra
terminal:

```bash
adb forward tcp:8080 tcp:8080
scripts/test-request.sh 127.0.0.1:8080 receipt
```

Más detalles: [protocolo](docs/protocolo.md), [decisiones de
diseño](docs/arquitectura.md) y [terminales](docs/terminales.md).

### Publicar una versión

Cambia `appVersionName` y `appVersionCode` en `gradle.properties`, súbelo y
etiqueta `vX.Y.Z`: el CI firma la APK y el AAB y crea la release. El AAB es el
que se sube a Google Play, donde firma Google. La firma usa los
secretos `EPOS_KEYSTORE_BASE64`, `EPOS_KEYSTORE_PASSWORD`, `EPOS_KEY_ALIAS` y
`EPOS_KEY_PASSWORD`; en local, un `keystore.properties` en la raíz.

## Autoría

- Claudi Martí Rovira
- WooW Noves Tecnologies SL (<https://woow.cat>)

## Licencia

[Apache-2.0](LICENSE); ver [NOTICE](NOTICE). La APK incluye bibliotecas de
terceros con sus propias licencias: AndroidX, Kotlin y Compose (Apache-2.0),
BouncyCastle (MIT) y el SDK de impresión de Sunmi.

Google Play y el logotipo de Google Play son marcas comerciales de Google LLC.
