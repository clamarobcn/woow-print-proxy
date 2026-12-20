# Protocolo

Qué acepta la app y qué responde. Es el subconjunto de *ePOS-Print XML* de Epson
que usa Odoo Point of Sale.

## Rutas

| Método y ruta | Función |
|---|---|
| `GET /` | `Hello from ePOS proxy`, para comprobar que responde |
| `POST /cgi-bin/epos/service.cgi` | Servicio ePOS. La *query* (`devid`, `timeout`) se ignora |
| `POST /p/{id}/cgi-bin/epos/service.cgi` | Igual; el `id` se ignora |
| `POST /usb/v1/printer/{id}/cgi-bin/epos/service.cgi` | Igual; el `id` se ignora |
| `POST /p/{id}/pstprnt` | Envía el cuerpo a la impresora sin tocarlo (ZPL) |
| `OPTIONS` en cualquier ruta | Permiso CORS previo |

Cuerpo máximo: 32 MiB. Se atiende una petición por conexión.

## CORS y red local

La página de Odoo está en otro origen, así que todas las respuestas llevan
`Access-Control-Allow-Origin: *`. El permiso previo se contesta con `204`, la
lista de métodos, el eco de `Access-Control-Request-Headers` y, si Chrome lo
pide, `Access-Control-Allow-Private-Network: true`.

## Respuesta del servicio ePOS

Siempre `200` y `application/xml`; el resultado va dentro:

```xml
<?xml version="1.0" encoding="UTF-8"?><response success="true" code="" status=""></response>
```

| `code` | Significado |
|---|---|
| vacío | Impreso |
| `SchemaError` | No hay `<epos-print>`, XML mal formado, elemento no admitido, imagen no válida o cuerpo demasiado grande |
| `TooManyRequests` | Cola llena |
| `EX_BADPORT` | Sin impresora, no se puede abrir o ha fallado la escritura |

La impresión en crudo usa códigos HTTP: `200`, `400` (cuerpo vacío), `413`
(demasiado grande), `429` (cola llena) y `500` (fallo de la impresora).

## Documento

Se toma el texto entre la primera apertura y el último cierre de `epos-print`;
lo que haya alrededor, como el sobre SOAP, no importa. Solo cuentan los hijos
directos, y los nombres de elementos y atributos no distinguen mayúsculas. Los
booleanos son `true`/`1` y `false`/`0`; con otro valor el atributo se ignora.

| Elemento | ESC/POS |
|---|---|
| Inicio de cada trabajo | `ESC @` |
| `<text>` | En este orden: `align` → `ESC a n`; `dw`/`dh` → `GS ! n` si alguno es verdadero; `font` → `ESC M n`; `em` → `ESC E n`; `ul` → `ESC - n`; texto en UTF-8 |
| `<feed line="n">` | `LF` × n, entre 1 y 255 (1 si falta o no es un número) |
| `<image>` | `ESC a n` si es `center` o `right`, y `GS v 0` en bandas de hasta 255 filas |
| `<cut>` | `GS V 65 10`, sea cual sea `type` |
| `<pulse>` | `ESC = 1` y `ESC p` para los pines 2 y 5 |

Las imágenes son de 1 bit por punto en base64, con filas completas a byte y el
bit más significativo a la izquierda. Si faltan datos se rechazan; si sobran, se
descartan. Un elemento desconocido rechaza el documento entero: es preferible a
imprimir un ticket incompleto sin avisar.

`testdata/` contiene peticiones de ejemplo (`fixtures/`) y los bytes exactos que
deben producir (`golden/`).

## Cola

Los trabajos se imprimen por orden. Pueden esperar hasta 100. Se escribe en
bloques de 8 KiB con un plazo de 5 s por bloque, y la petición no se contesta
hasta que el trabajo termina. La impresora se abre con el primer trabajo y se
cierra al vaciarse la cola. Odoo deja de esperar a los 15 s.

## Referencias

- Epson, *ePOS-Print XML User's Manual* y *ESC/POS Command Reference*.
- USB-IF, *USB Device Class Definition for Printing Devices 1.1*.
- Chrome, *Local Network Access*.
