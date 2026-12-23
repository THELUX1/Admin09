# Permisos necesarios en Nébula Admin

La aplicación sigue el principio de **mínimo privilegio**: **no** solicita permisos amplios de almacenamiento (`READ_EXTERNAL_STORAGE`, `READ_MEDIA_IMAGES` ni `MANAGE_EXTERNAL_STORAGE`). En su lugar utiliza el sistema moderno y persistente de Android (**Storage Access Framework**).

---

## 1. Acceso persistente a la carpeta vigilada (SAF)

- **Qué es:** Permiso otorgado por el usuario al elegir una carpeta mediante el selector nativo de Android (`ACTION_OPEN_DOCUMENT_TREE`).
- **Por qué es necesario:** Permite leer los archivos `.zip`, `.cbz` y subcarpetas de imágenes nuevas en segundo plano, incluso después de reiniciar el teléfono.
- **Cómo otorgarlo:**
  1. Abre **Nébula Admin**.
  2. Ve a la pestaña **Vigilancia**.
  3. Pulsa **Elegir carpeta**.
  4. Navega hasta tu carpeta de descargas de manga/manhwa (ej. `Download/Nebula`).
     > Android no permite seleccionar la raíz directa de `Download/` en algunas versiones: crea una subcarpeta como `Download/Nebula` y selecciónala.
  5. Pulsa **Usar esta carpeta → Permitir**.
- **Persistencia:** La app llama a `takePersistableUriPermission()`, por lo que **no se pierde al reiniciar el dispositivo**. Si en algún momento revocas el permiso desde el sistema o eliminas la carpeta, la app registrará un aviso y solo tendrás que volver a elegirla.

## 2. Notificaciones (`POST_NOTIFICATIONS` — Android 13+)

- **Por qué es necesario:** Mostrar la barra de progreso en vivo mientras se suben capítulos a Telegram y avisarte cuando se detectan archivos nuevos o errores en la cola.
- **Cómo otorgarlo:**
  - En la pestaña **Vigilancia → Permisos del sistema**, pulsa **Permitir notificaciones de progreso** y acepta el cuadro del sistema.
  - Si lo denegaste anteriormente: **Ajustes del teléfono → Apps → Nébula Admin → Notificaciones → Activar**.

## 3. Ejecución sin restricciones de batería (Recomendado)

- **Por qué es necesario:** Algunos fabricantes (Xiaomi/MIUI, Samsung, Huawei, Oppo, Realme) matan o retrasan los trabajos de `WorkManager` en segundo plano si la batería está en modo "Optimizado" o "Restringido".
- **Cómo otorgarlo:**
  1. En **Vigilancia → Permisos del sistema**, pulsa **Ajustes de batería (sin restricciones)**.
  2. Busca **Nébula Admin**.
  3. Selecciona **Sin restricciones** (o **No optimizar**).
  4. En MIUI/HyperOS o ColorOS, opcionalmente activa **Inicio automático** para **Nébula Admin**.

## 4. Permisos automáticos (de instalación)

Estos se conceden automáticamente al instalar el APK y no requieren acción manual:

| Permiso | Propósito |
| --- | --- |
| `INTERNET` | Conectar con Firebase Auth/Firestore, Telegram Bot API, Cloudflare Worker y Groq. |
| `ACCESS_NETWORK_STATE` | Esperar automáticamente a tener red (o Wi-Fi si activas *Subir solo con Wi-Fi*). |
| `RECEIVE_BOOT_COMPLETED` | Confirmar que la vigilancia periódica siga activa tras reiniciar el teléfono. |
| `FOREGROUND_SERVICE` / `FOREGROUND_SERVICE_DATA_SYNC` | Mantener vivas las subidas largas de capítulos sin que Android detenga el proceso. |
