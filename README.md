# Hunter Km

App Android para repartir el combustible de la Changan Hunter según los km que maneja cada uno.

- **Detecta solo cuándo estás en la camioneta**, de tres formas:
  - **Etiqueta Bluetooth de la Hunter** (Xiaomi Tag u otra de Google Find Hub / Apple Find My): el celular la busca en segundo plano; cuando la ve muy cerca y el carro arranca, empieza a medir con el GPS. Cuando deja de verla 4 minutos, cierra el viaje.
  - **Bluetooth de la radio** (si la Hunter tiene): al conectarse empieza; al desconectarse espera 3 minutos y cierra.
  - **Botón** "Iniciar viaje", siempre disponible.
  - **Aviso "¿Vas en el Chango?"**: si el celular va a velocidad de carro y no hay viaje, pregunta con una notificación; "Sí, manejo yo" empieza el viaje.
- **Cuadre con el odómetro (km sin dueño):** si un viaje no se registró, el odómetro lo delata. Ver abajo.
- **Sabe quién maneja:** cada celular se configura con el nombre de su dueño.
- **Recargas:** quién pagó, cuántos soles y la autonomía antes y después. Con eso calcula el costo real por km (tus fotos del 18/12: S/ 50 subieron la autonomía de 259 a 386 km, o sea S/ 0.39 por km).
- **Reparto semanal:** km de cada uno, cuánto consumió, cuánto puso, quién le pasa cuánto a quién para quedar a mano, y cuánto debería poner cada uno la semana siguiente.
- **Los dos celulares ven lo mismo** si conectas AWS Amplify. Sin Amplify funciona igual, pero cada celular solo ve lo suyo.
- **Página web** (`web/`) para ver el resumen desde la compu o agregarla al celular como PWA.

## Cómo decide el reparto

1. **Porcentaje de uso** = los km de cada uno ÷ los km de los dos en la semana (lunes a domingo).
2. **Consumo de cada uno** = lo que se echó de combustible esa semana × su porcentaje. Si esa semana nadie echó, usa km × costo por km (soles de las últimas recargas ÷ autonomía que agregaron, o 0.39 de Ajustes).
3. **Saldo** = lo que puso − lo que le tocaba. Para quedar a mano, el que puso de menos le pasa al otro lo que le falta.
4. **Próxima semana:** los S/ 100 (50 + 50) repartidos según el porcentaje de esta semana.

Ejemplo: los dos ponen S/ 50; tú manejas 20 km y tu hermano 80 km (20 % y 80 %). De los S/ 100 te tocan S/ 20 y a él S/ 80, así que tu hermano te pasa S/ 30, o la semana siguiente ponen S/ 20 y S/ 80.

¿Por qué km del GPS y no la autonomía? La autonomía es lo que el tablero calcula que queda, y sube o baja según cómo se maneja; para eso servían las fotos. La app mide los km reales de cada viaje sin fotos. Si en la ciudad la autonomía baja más rápido que los km, igual afecta a los dos, así que el porcentaje sale parecido.

## Instalar el APK

### Opción A: GitHub lo construye solo

1. Sube esta carpeta a un repositorio de GitHub (ya está en `KM-TRACKER`).
2. Cada `push` a `main` corre el workflow **APK** (pestaña *Actions*). Al terminar, descarga el artefacto `hunter-km-apk` (es un .zip con el `.apk` adentro).
3. En el celular: abre el `.apk` y permite "instalar apps desconocidas" para el navegador o el gestor de archivos.

### Opción B: en tu compu con Android Studio (sin GitHub Actions)

1. Instala Android Studio y ábrelo.
2. *File → Open* → elige la carpeta del repo `KM-TRACKER` (clónalo antes con `git clone`). Espera a que termine el "Gradle sync" (la primera vez descarga el SDK y tarda unos minutos).
3. *Build → Build App Bundle(s) / APK(s) → Build APK(s)*. Al terminar, toca **locate** en el aviso: el archivo es `app/build/outputs/apk/debug/app-debug.apk`.
4. Pásalo al celular (cable, Drive o WhatsApp a ti mismo), ábrelo y permite "instalar apps desconocidas" cuando lo pida.
5. Si el celular está conectado por cable con la depuración USB activada, puedes tocar ▶ (*Run*) y Android Studio lo instala directo.

Haz lo mismo en el celular de tu hermano: tiene que ser el mismo APK para que, al actualizar, Android no pida desinstalar.

Por terminal:

```bash
# Requiere JDK 17 y el Android SDK (Android Studio lo instala)
./gradlew :core:test :app:assembleRelease
# APK en app/build/outputs/apk/release/app-release.apk
adb install -r app/build/outputs/apk/release/app-release.apk
```

### Firma (para poder actualizar sin desinstalar)

Sin configurar nada, el APK se firma con una clave de debug. En GitHub cada build genera una distinta, así que para actualizar habría que desinstalar primero (y se pierden los datos que no estén en Amplify). Para evitarlo, crea una clave una vez:

```bash
keytool -genkeypair -v -keystore hunter.jks -alias hunter -keyalg RSA -keysize 2048 -validity 10000
base64 -w0 hunter.jks   # copia el resultado
```

y guárdala en el repo como secrets `HUNTER_KEYSTORE_BASE64` y `HUNTER_KEYSTORE_PASSWORD` (Settings → Secrets and variables → Actions). Localmente: `HUNTER_KEYSTORE=/ruta/hunter.jks HUNTER_KEYSTORE_PASSWORD=... ./gradlew :app:assembleRelease`.

## Configurar en cada celular

1. Si vas a usar la radio: **empareja** el celular con la radio de la Hunter (Ajustes de Bluetooth del celular).
2. Abre Hunter Km → **Ajustes**:
   - Nombres de los dos conductores y **de quién es este celular**.
   - **Aprender la etiqueta**: siéntate en la Hunter con la etiqueta en su sitio y tócalo; escucha 15 s y guarda el tipo de etiqueta y la señal mínima.
   - **Elegir radio de la Hunter** (opcional) → toca el equipo de la camioneta.
   - **Dar permisos** (tócalo varias veces hasta que todo salga con ✓): ubicación precisa, ubicación **"Permitir todo el tiempo"**, dispositivos cercanos (Bluetooth), notificaciones y batería **sin restricción**.
   - Guardar.
3. Súbete y arranca. Con la etiqueta, primero sale "Etiqueta de la Hunter cerca: confirmando viaje…" y, cuando pasas los 15 km/h, cambia a "Viaje de … en la Hunter" (cuenta desde que viste la etiqueta). Con la radio, el viaje empieza al conectarse. Tiene botones **Terminar** y **No manejo yo** (si ibas de copiloto).

En celulares Xiaomi, Huawei, Oppo o Samsung con ahorro de batería agresivo, además pon la app en "Sin restricciones" / "Inicio automático" en los ajustes de batería del fabricante.

Si Android no deja iniciar solo (falta algún permiso), sale una notificación "Estás en la Hunter": tócala y el viaje empieza.

## Compartir datos entre los dos celulares (AWS Amplify Gen 2)

El backend está en `amplify/`: una API GraphQL (AppSync) con dos tablas (DynamoDB) y una función que revisa el **código secreto de la camioneta** en cada llamada. No hay usuarios ni contraseñas: quien tenga el código puede leer y escribir.

1. En la consola de AWS abre **AWS Amplify** → *Create new app* → *GitHub* → elige `KM-TRACKER`, rama `main`. Amplify detecta `amplify.yml` solo.
2. Antes del primer despliegue (o si falla por esto), ve a *Hosting → Secrets* y crea el secreto **`CAR_CODE`** con un código largo y raro (12+ caracteres). Ese código es la contraseña de sus datos.
3. Espera a que termine el despliegue. Publica la página `web/` y, junto a ella, `amplify_outputs.json`: ahí está la **URL de la API** (`data.url`, termina en `/graphql`). No tiene secretos.
4. En Ajustes de la app (en los dos celulares) pon esa URL y el mismo `CAR_CODE`.

Para probar sin la consola: `npm install`, `npx ampx sandbox secret set CAR_CODE` y `npx ampx sandbox` (necesita credenciales de AWS en tu compu); genera `amplify_outputs.json` en la raíz.

La app sube y baja datos al abrirse, al guardar una recarga y al terminar cada viaje. Con dos personas el uso es mínimo (unos cientos de llamadas por semana).

## Página web (opcional)

`web/` es una página estática (PWA) con el mismo resumen semanal. Amplify Hosting la publica sola con cada push; la URL de la API se llena sola y solo pides el código de la camioneta.

## Estructura

```
core/      Cálculo del reparto y filtro del GPS (Kotlin puro, con pruebas)
app/       App Android (sin librerías externas: GPS, Bluetooth, notificaciones, Amplify por GraphQL)
amplify/   Backend AWS Amplify Gen 2 (datos + función que valida el código de la camioneta)
web/       Resumen web (PWA)
```

## Km sin dueño: el cuadre con el odómetro

Ninguna detección es perfecta (un celular que no se conectó, uno sin batería, alguien que manejó sin la app). Por eso la app no depende solo de detectar: **cuadra con el odómetro**.

1. Escribe el número del odómetro en cada recarga (campo "Odómetro" en Recargas), sin foto. Si pasa una semana con viajes y nadie lo anotó, Inicio te lo pide; también puedes anotarlo cuando quieras con **Solo anotar el odómetro**.
2. Entre dos lecturas, la app compara los km del odómetro con la suma de los viajes registrados.
3. Si faltan 2 km o más, en Inicio aparece **Km sin dueño**. Toca la línea y elige: los manejó uno, el otro, mitad y mitad, o según lo que manejó cada uno en ese periodo.
4. Los km elegidos se guardan como viajes "km sin dueño" y entran al reparto de la semana de la segunda lectura.

El GPS suele medir 1 a 3 % menos que el odómetro, así que es normal ver unos pocos km sin dueño en cada periodo; "según lo que manejó cada uno" los reparte justo. Si siempre salen, ajusta "Corrección GPS vs odómetro" en Ajustes.

## El aviso "¿Vas en el Chango?"

Usa el proveedor de ubicación **pasivo** de Android: no prende el GPS por su cuenta, solo recibe las ubicaciones que el celular ya calcula para otras apps. Por eso no gasta batería, pero puede llegar unos minutos tarde o, en un celular que casi no pide ubicación, no llegar. También salta si vas en taxi o en otro carro: toca **No** y no pregunta otra vez en 45 minutos. Necesita la ubicación en "Permitir todo el tiempo".

La alternativa más precisa es el reconocimiento de actividad de Google ("en vehículo"), que necesita las librerías de Google Play; se puede agregar si el aviso pasivo se queda corto.

## Detección por la etiqueta: cómo funciona y su riesgo

Las etiquetas de Find Hub y Find My **cambian su dirección y su identificador cada 15 minutos más o menos**, a propósito, para que nadie pueda seguir a una persona. Por eso el celular **no puede saber con certeza que es tu etiqueta**: solo ve "una etiqueta de Google (o de Apple) muy cerca".

Para no contar viajes que no son de la Hunter, la app pide tres cosas a la vez:

1. Una etiqueta **del mismo tipo** que la que aprendiste (Google o Apple).
2. **Señal fuerte**, igual o mayor que la medida dentro de la camioneta menos 12 dBm (o sea, a uno o dos metros).
3. Que el celular se mueva **a más de 15 km/h** dentro de los 6 minutos siguientes y con la etiqueta aún cerca. Si no, se descarta sin guardar nada y espera 10 minutos antes de volver a intentar.

Lo que puede salir mal:

- **Falsos viajes:** si vas en un taxi o en el carro de alguien que lleva otra etiqueta del mismo tipo pegada a ti, la app puede creer que es la Hunter. Se arregla con **No manejo yo** en la notificación o descartando el viaje en la lista.
- **Viajes que no se detectan:** Android a veces no reporta la etiqueta si está "junto a su dueño" (el celular donde se registró), y algunos celulares retrasan los escaneos en segundo plano varios minutos. En ese caso el viaje empieza tarde o no empieza: usa el botón.
- **Gasto de batería:** el escaneo en segundo plano es de bajo consumo, pero sí gasta algo más.

Si quieren algo 100 % seguro, las opciones son el Bluetooth de la radio (si la Hunter lo tiene) o una baliza BLE de identificador fijo (iBeacon/Eddystone, unos S/ 30) pegada en la camioneta; la app se puede ajustar para reconocerla por su identificador.

## Limitaciones conocidas

- La distancia es del GPS del celular; suele salir 1 a 3 % menor que el odómetro. Compara un viaje con el tablero y ajusta "Corrección GPS" en Ajustes.
- Si la radio de la Hunter acepta dos celulares a la vez y los dos van en el carro, los dos registran el viaje: el que no maneja toca **No manejo yo**.
- La detección por etiqueta no es 100 % segura (ver la sección anterior).
