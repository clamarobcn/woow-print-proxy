# Terminales Android: checklist de pruebas y ajustes por fabricante

## Checklist para validar un terminal nuevo

Rellena una fila por terminal probado y añádela a la tabla del final.

1. **Datos del terminal**: marca, modelo, versión de Android (Ajustes → Acerca del
   teléfono) y versión de Chrome (`chrome://version`).
2. **Instalar la APK** (`woow-print-proxy-vX.Y.Z.apk`): habilitar "orígenes desconocidos" si
   hace falta. Abrir la app; aceptar el permiso de notificaciones (Android 13+).
3. **Excluir de la optimización de batería** (botón en la app) y, según marca, activar
   el auto‑inicio (tabla más abajo).
4. **Elegir la impresora** (USB → aparece en la lista; tocar para dar permiso; marcar
   "Usar siempre"). Pulsar **Ticket de prueba**: debe salir el ticket con el patrón de
   tablero. Pulsar **Abrir cajón** si hay cajón.
5. **Odoo**: Punto de venta → Configuración → Ajustes → Dispositivos conectados →
   Impresoras de recibos → Crear: tipo *ePOS*, *Printer IP Address* =
   `127.0.0.1:8080`, marcar *Use Local Network Access*, tamaño de papel 80 o 58.
   Guardar y abrir la sesión de TPV **en Chrome en el mismo terminal**.
6. **Primera impresión desde Odoo**: Chrome muestra el aviso de red local ("¿Permitir
   que … busque y se conecte a dispositivos de tu red local?" o "Apps en el
   dispositivo") → Permitir. El ticket debe imprimirse y aparecer en "Últimas
   peticiones" de la app con el origen `https://….odoo.com`.
7. **Reinicio**: apagar y encender el terminal; comprobar que la notificación "ePOS
   Proxy" reaparece sola y que Odoo imprime sin abrir la app.
8. **Reconexión USB**: desenchufar y enchufar la impresora con el TPV abierto;
   imprimir de nuevo.
9. **Doze**: dejar el terminal 30 min con la pantalla apagada y volver a imprimir.

Si el paso 6 falla con *PRINTER_NOT_REACHABLE* en Odoo y la app no registra ninguna
petición, Chrome ha bloqueado la petición: comprobar la versión de Chrome (≥ 142 para
Local Network Access; si el terminal tiene Android ≤ 9, Chrome se queda en 138 y la
petición a `127.0.0.1` debería pasar igualmente). Si registra la petición pero falla,
el problema está en la impresora (ver el error en la lista).

## Ajustes de batería y segundo plano por fabricante

Fuente de referencia: [dontkillmyapp.com](https://dontkillmyapp.com). En terminales de
TPV lo habitual es dejar la app en auto‑inicio y sin restricciones.

| Fabricante | Dónde |
|---|---|
| **Android estándar (AOSP, Pixel)** | Ajustes → Apps → WooW Print Proxy → Batería → *Sin restricciones*. El botón "Abrir ajustes" de la app lleva a la lista. |
| **Sunmi** | Ajustes → Apps → WooW Print Proxy → Batería → Sin restricciones. En SunmiOS 3+: Ajustes → Seguridad → "Autoarranque" → activar WooW Print Proxy. En la app, elegir **Interna → Sunmi** (usa el SDK oficial; no hace falta USB). |
| **iMin** | Ajustes → Apps y notificaciones → WooW Print Proxy → Batería → Sin restricciones; iMinOS: "Gestión de inicio" → permitir. |
| **PAX (PayDroid)** | Ajustes → Batería → Optimización de batería → Todas las apps → WooW Print Proxy → No optimizar. |
| **Telpo** | Ajustes → Apps → Inicio automático → activar. |
| **Xiaomi / Redmi (MIUI/HyperOS)** | Ajustes → Apps → Gestionar apps → WooW Print Proxy → *Inicio automático* ON y *Ahorro de batería* → Sin restricciones. En "Recientes", bloquear la app (candado). |
| **Huawei / Honor (EMUI)** | Ajustes → Batería → Inicio de aplicaciones → WooW Print Proxy → gestión manual: inicio automático, inicio secundario y ejecución en segundo plano. |
| **Oppo / Realme / OnePlus (ColorOS)** | Ajustes → Batería → Más ajustes → Optimizar apps en segundo plano → WooW Print Proxy → OFF; Gestor de aplicaciones → Inicio automático ON. |
| **Samsung (One UI)** | Ajustes → Batería → Límites de uso en segundo plano → quitar de "Apps en suspensión" y añadir a "Apps que nunca se suspenden". |
| **Lenovo / TCL / Hisense** | Ajustes → Batería → Optimización → WooW Print Proxy → No optimizar; "Gestor de arranque" → permitir. |

## Terminales probados

| Terminal | Android | Chrome | Impresora | USB | Arranque | Resultado | Fecha |
|---|---|---|---|---|---|---|---|
| iMin I22D01 (D1) · Wi‑Fi 192.168.0.x · sin Bluetooth | 11 | (anotar) | Unyka 80 mm USB, `1fc9:2016` "Printer-80" | pendiente | pendiente | v0.1.x en prueba; v0.2.1 pendiente | 2026-10-26 |
