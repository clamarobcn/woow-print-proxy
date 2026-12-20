# Decisiones de diseño

## Servidor HTTP propio

Tiene que atender unas pocas peticiones por ticket desde un navegador local.

| Opción | Motivo para descartarla |
|---|---|
| Ktor CIO | Añade Ktor, kotlinx-io y sus dependencias para usar una parte mínima |
| NanoHTTPD | Última versión de 2016 |
| Servidor propio | **Elegido**: unas 400 líneas con límites explícitos y sin dependencias |

Se cierra cada conexión tras la respuesta. Así se evita gestionar conexiones
persistentes, y las preconexiones vacías de Chrome no estorban.

## Una conexión nueva por apertura

`PrinterDevice` describe la impresora y `PrinterConnection` es una apertura
concreta. Las escrituras corren en un hilo aparte con plazo. Si una se atasca, se
cierra esa conexión y se abandona su hilo, sin que pueda interferir en la
siguiente.

## Certificados con BouncyCastle

Ni Java ni Android ofrecen una API pública para crear certificados X.509. Las
alternativas eran codificar ASN.1 a mano, más frágil, o incluir un certificado
fijo en la APK, que compartirían todos los terminales. R8 elimina la parte de la
biblioteca que no se usa.

Las claves se guardan en la carpeta privada de la app, fuera de las copias de
seguridad. No se usa PKCS#12 porque abrirlo en Android llegó a tardar unos 15 s
en el emulador y, con la contraseña dentro de la app, no protegería nada.

## Ajustes repartidos desde memoria

`SettingsStore` guarda en DataStore pero publica los cambios desde memoria. Al
observar DataStore directamente, un cambio guardado durante su primera lectura
podía no llegar a los observadores.

## Compatibilidad con 0.1.x

Se conservan el `applicationId`, la firma, el nombre del almacén de ajustes, sus
claves y el JSON de la impresora. Cambiar cualquiera de ellos obliga a
reconfigurar, o incluso reinstalar, cada terminal.

## Impresoras USB

Se reconocen por la clase USB 7. `KnownPrinters` añade modelos de clase propia
del fabricante, cada uno con la fuente del dato. El resto se puede elegir a mano
en «Dispositivos USB no reconocidos».
