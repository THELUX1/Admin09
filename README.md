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


## Instalación en tu teléfono Android

1. Transfiere el archivo `.apk` a tu teléfono (o descárgalo directo desde GitHub Actions).
2. Toca el APK para instalarlo.
3. Si Android lo solicita, habilita **"Instalar apps desconocidas"** para tu navegador o gestor de archivos.
4. Abre **Nébula Admin**, revisa las credenciales si no las inyectaste por GitHub Secrets, inicia sesión con tu cuenta de administrador y configura tu carpeta en la pestaña **Vigilancia**.

## Documentación adicional

- [PERMISOS.md](./PERMISOS.md): permisos necesarios y cómo otorgarlos.
- [MANUAL_DE_USO.md](./MANUAL_DE_USO.md): guía completa de uso paso a paso.
