# Hunter Km

App Android para repartir el combustible de la Changan Hunter según los km que maneja cada uno.

- **Detecta solo cuándo estás en la camioneta:** al conectarse tu celular al Bluetooth de la radio empieza a medir con el GPS; al desconectarse espera 3 minutos y cierra el viaje.
- **Sabe quién maneja:** cada celular se configura con el nombre de su dueño.
- **Recargas:** quién pagó, cuántos soles y la autonomía antes y después. Con eso calcula el costo real por km (tus fotos del 18/12: S/ 50 subieron la autonomía de 259 a 386 km, o sea S/ 0.39 por km).
- **Reparto semanal:** km de cada uno, cuánto consumió, cuánto puso, quién le pasa cuánto a quién para quedar a mano, y cuánto debería poner cada uno la semana siguiente.
- **Los dos celulares ven lo mismo** si conectas Supabase (gratis). Sin Supabase funciona igual, pero cada celular solo ve lo suyo.
- **Página web** (`web/`) para ver el resumen desde la compu o agregarla al celular como PWA.

## Cómo decide el reparto

1. **Costo por km** = soles de las últimas recargas ÷ km de autonomía que agregaron. Si no hay recargas con autonomía, usa el valor de Ajustes (0.39 por defecto).
2. **Consumo de cada uno** = sus km de la semana × costo por km.
3. **Saldo** = lo que puso − lo que consumió. Lo que sobra queda en el tanque y es de los dos por igual, así que para quedar a mano el de menor saldo le pasa al otro la mitad de la diferencia.
4. **Próxima semana:** los S/ 100 (50 + 50) repartidos según los km de esta semana.

Ejemplo: los dos ponen S/ 50; tú manejas 20 km y tu hermano 80 km. Consumo: S/ 7.87 y S/ 31.50. Tu hermano te pasa S/ 11.81, o la semana siguiente ponen S/ 20 y S/ 80.

## Instalar el APK

### Opción A: GitHub lo construye solo

1. Sube esta carpeta a un repositorio privado de GitHub.
2. Cada `push` a `main` corre el workflow **APK** (pestaña *Actions*). Al terminar, descarga el artefacto `hunter-km-apk` (es un .zip con el `.apk` adentro).
3. En el celular: abre el `.apk` y permite "instalar apps desconocidas" para el navegador o el gestor de archivos.

### Opción B: en tu compu con Android Studio

```bash
# Requiere JDK 17 y el Android SDK (Android Studio lo instala)
./gradlew :core:test :app:assembleRelease
# APK en app/build/outputs/apk/release/app-release.apk
adb install -r app/build/outputs/apk/release/app-release.apk
```

### Firma (para poder actualizar sin desinstalar)

Sin configurar nada, el APK se firma con una clave de debug. En GitHub cada build genera una distinta, así que para actualizar habría que desinstalar primero (y se pierden los datos que no estén en Supabase). Para evitarlo, crea una clave una vez:

```bash
keytool -genkeypair -v -keystore hunter.jks -alias hunter -keyalg RSA -keysize 2048 -validity 10000
base64 -w0 hunter.jks   # copia el resultado
```

y guárdala en el repo como secrets `HUNTER_KEYSTORE_BASE64` y `HUNTER_KEYSTORE_PASSWORD` (Settings → Secrets and variables → Actions). Localmente: `HUNTER_KEYSTORE=/ruta/hunter.jks HUNTER_KEYSTORE_PASSWORD=... ./gradlew :app:assembleRelease`.

## Configurar en cada celular

1. **Empareja** el celular con la radio de la Hunter (Ajustes de Bluetooth del celular), si no lo está.
2. Abre Hunter Km → **Ajustes**:
   - Nombres de los dos conductores y **de quién es este celular**.
   - **Elegir radio de la Hunter** → toca el equipo de la camioneta.
   - **Dar permisos** (tócalo varias veces hasta que todo salga con ✓): ubicación precisa, ubicación **"Permitir todo el tiempo"**, dispositivos cercanos (Bluetooth), notificaciones y batería **sin restricción**.
   - Guardar.
3. Súbete, prende la camioneta y espera a que el celular se conecte a la radio: aparece la notificación "Viaje de … en la Hunter". Tiene botones **Terminar** y **No manejo yo** (si ibas de copiloto).

En celulares Xiaomi, Huawei, Oppo o Samsung con ahorro de batería agresivo, además pon la app en "Sin restricciones" / "Inicio automático" en los ajustes de batería del fabricante.

Si Android no deja iniciar solo (falta algún permiso), sale una notificación "Estás en la Hunter": tócala y el viaje empieza.

## Compartir datos entre los dos celulares (Supabase)

1. Crea un proyecto gratis en Supabase.
2. *SQL Editor* → pega `supabase/schema.sql` → *Run*.
3. *Project Settings → API*: copia la **Project URL** y la clave **anon public**.
4. En Ajustes de la app (en los dos celulares) pon la URL, la clave y el **mismo código de la camioneta** (6+ caracteres, mejor largo y raro). Ese código es la "contraseña" de sus datos: las políticas de la base solo muestran filas con ese código.

La app sube y baja datos al abrirse, al guardar una recarga y al terminar cada viaje.

## Página web (opcional)

`web/` es una página estática (PWA) con el mismo resumen semanal. Ábrela con cualquier hosting estático (por ejemplo Vercel o GitHub Pages) o localmente con `npx serve web`, y pon los mismos datos de Supabase.

## Estructura

```
core/      Cálculo del reparto y filtro del GPS (Kotlin puro, con pruebas)
app/       App Android (sin librerías externas: GPS, Bluetooth, notificaciones, Supabase por REST)
supabase/  Tablas y políticas de seguridad
web/       Resumen web (PWA)
```

## Limitaciones conocidas

- La distancia es del GPS del celular; suele salir 1 a 3 % menor que el odómetro. Compara un viaje con el tablero y ajusta "Corrección GPS" en Ajustes.
- Si la radio de la Hunter acepta dos celulares a la vez y los dos van en el carro, los dos registran el viaje: el que no maneja toca **No manejo yo**.
- El rastreador GPS de la camioneta no se usa todavía. Si su plataforma tiene API (por ejemplo, Traccar o similares), se puede leer de ahí el recorrido y usar la app solo para saber quién manejaba.
