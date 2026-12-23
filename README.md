# Nébula Admin (Android)

Aplicación Android nativa (Kotlin + Jetpack Compose + Material 3) que replica el panel de administración web de **Nébula** y añade **detección automática de nuevos capítulos en segundo plano** mediante **Storage Access Framework (SAF)**, **Room** y **WorkManager**.

## Características principales

- **100% compatible con Firestore y Telegram Bot API existentes**:
  - Colecciones `works`, `works/{id}/chapters`, `shop_items` y `config/app` (invalidación de caché).
  - Subida de imágenes a Telegram con detección de GIFs, relación de aspecto extrema (`>20`), dimensiones máximas (`width+height > 10000`), y modo documento forzado para capítulos de menos de 30 páginas.
  - Eliminación de mensajes en Telegram (`deleteMessages`) en bloques de 100 IDs.
- **Límite estricto de Telegram (20 mensajes/minuto por chat)**:
  - `TelegramRateLimiter` con ventana deslizante persistente en Room.
  - Reintentos automáticos ante HTTP `429` (`retry_after`) y errores de red.
  - **Reanudación página a página**: si se corta Internet o se cierra la app, continúa exactamente en la siguiente página sin re-subir las anteriores.
- **Vigilancia automática de carpetas en segundo plano**:
  - Permiso SAF persistente entre reinicios (sin necesitar `MANAGE_EXTERNAL_STORAGE`).
  - Interruptor ON/OFF desde Inicio o Vigilancia.
  - Frecuencia configurable (15 min, 30 min, 1 h, 3 h, 6 h) + botón **Escanear ahora**.
  - Detecta archivos `.zip` / `.cbz` y subcarpetas con imágenes sueltas.
- **Autocompletar con Groq IA**: mismo prompt y formato JSON del panel web.
- **Tienda y Cofres**: gestión de avatares y marcos con subida directa a Telegram.

## Compilación automática en GitHub Actions

1. Sube este proyecto a un repositorio en GitHub (preferiblemente **privado**).
2. *(Opcional pero recomendado)* En **Settings → Secrets and variables → Actions**, añade los secrets que quieras pre-cargar en el APK:
   - `NEBULA_FIREBASE_API_KEY`
   - `NEBULA_FIREBASE_PROJECT_ID` (ej: `stream-hs`)
   - `NEBULA_FIREBASE_APP_ID`
   - `NEBULA_FIREBASE_AUTH_DOMAIN`
   - `NEBULA_FIREBASE_STORAGE_BUCKET`
   - `NEBULA_FIREBASE_MESSAGING_SENDER_ID`
   - `NEBULA_ADMIN_UID`
   - `NEBULA_WORKER_URL`
   - `TELEGRAM_BOT_TOKEN`
   - `TELEGRAM_CHAT_ID`
   - `GROQ_API_KEY`
   > **Nota:** Si no defines estos secrets en GitHub, el APK igualmente compilará sin errores y podrás introducirlos una sola vez dentro de la app en **Configurar credenciales / Ajustes**.
3. Para activar la compilación automática en GitHub, entra a tu repositorio en GitHub, abre `ci/build.yml`, copia su contenido y créalo como **`.github/workflows/build.yml`** (GitHub bloquea subir directamente `.github/workflows/` desde tokens sin permiso `workflow`).
4. Cada `push` a `main` o `master` (o ejecución manual desde la pestaña **Actions**) ejecutará el workflow y generará el artefacto **`nebula-admin-debug-apk`**.

### Compilación Release firmada (opcional)

Si además quieres que GitHub Actions genere un APK Release firmado, añade:
- `KEYSTORE_BASE64`: tu keystore `.jks` codificado en Base64 (`base64 -w0 my-upload-key.jks`).
- `STORE_PASSWORD`: contraseña del keystore.
- `KEY_PASSWORD`: contraseña de la clave `upload`.

## Compilación local

```bash
cp .env.example .env
# Edita .env con tus credenciales si quieres inyectarlas en BuildConfig
chmod +x gradlew
./gradlew assembleDebug
```

El APK se generará en `app/build/outputs/apk/debug/app-debug.apk`.

## Instalación en tu teléfono Android

1. Transfiere el archivo `.apk` a tu teléfono (o descárgalo directo desde GitHub Actions).
2. Toca el APK para instalarlo.
3. Si Android lo solicita, habilita **"Instalar apps desconocidas"** para tu navegador o gestor de archivos.
4. Abre **Nébula Admin**, revisa las credenciales si no las inyectaste por GitHub Secrets, inicia sesión con tu cuenta de administrador y configura tu carpeta en la pestaña **Vigilancia**.

## Documentación adicional

- [PERMISOS.md](./PERMISOS.md): permisos necesarios y cómo otorgarlos.
- [MANUAL_DE_USO.md](./MANUAL_DE_USO.md): guía completa de uso paso a paso.
