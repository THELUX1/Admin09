# Manual de Uso — Nébula Admin (Android)

## 1. Primera configuración e inicio de sesión

1. Abre **Nébula Admin**.
2. Si no compilaste el APK con GitHub Secrets, pulsa **Configurar credenciales** en la pantalla de inicio de sesión y completa:
   - **Firebase API Key**, **Project ID** (`stream-hs`), **App ID** y demás datos de tu `firebase-config.js`.
   - **Admin UID permitido** (`f5u3nXAQbLTVoDtR65MtclCgf0l1`).
   - **Cloudflare Worker URL** (`https://nebula-upload.cristiandeniz669.workers.dev`).
   - **Telegram Bot Token** y **Chat ID** (el mismo bot/canal de `telegram-utils.js`).
   - **Groq API Key** (opcional, solo para el botón **IA** de autocompletar obras).
3. Pulsa **Guardar Configuración**.
4. Inicia sesión con tu correo y contraseña de administrador de Nébula.
   - También puedes editar estos valores y probar tu bot con **Probar conexión con Telegram** en la pestaña **Ajustes**.

---

## 2. Inicio (Dashboard)

- Muestra el resumen en tiempo real: **Total Obras**, **Total Capítulos**, **En Cola** y **Auto-subidos**.
- Incluye un interruptor rápido para **activar/desactivar la vigilancia automática** sin entrar a otra pantalla.
- Botón **Escanear ahora** para revisar tu carpeta al instante.
- Lista de **Últimas obras agregadas** con acceso directo a edición.

---

## 3. Gestión de Obras y Capítulos

1. Ve a la pestaña **Obras**.
2. Usa el buscador o los filtros (**Todas**, **Destacadas**, **Mantenimiento**, **Manga**, **Manhwa**, **Manhua**, **Webtoon**).
3. Pulsa **Nueva** para crear una obra o el icono de lápiz para editar una existente.
4. En el editor:
   - Escribe el título y pulsa **IA** para autocompletar con Groq (tipo, estado, autor, artista, sinopsis, géneros, títulos alternativos, año y demografía).
   - Activa **Destacar esta obra en el inicio** o redacta un **Aviso de mantenimiento** (igual que en la web, el contador `maintenanceNoticeVersion` se incrementa automáticamente cuando cambia el texto).
   - Pulsa **Subir Portada a Telegram** o **Subir Banner a Telegram** para subir imágenes directo desde la galería (sin permisos de almacenamiento gracias al Android Photo Picker).
   - Guarda la obra para habilitar **Gestión de Capítulos**:
     - **Crear lote**: genera N capítulos vacíos consecutivos.
     - **Importar archivos ZIP / CBZ**: selecciona varios archivos a la vez; la app detecta el número de capítulo (`Capitulo 1.cbz`, `Cap 12.5.zip`, `Chapter 5.cbz`, etc.), los crea si no existen y los mete en la cola.
     - **Subida individual**: toca el icono de nube en un capítulo específico para subir su ZIP/CBZ.
     - **Borrar capítulo / Borrar todos**: elimina de Firestore e intenta borrar también los mensajes en Telegram (menores de 48h).

---

## 4. Vigilancia Automática de Carpetas (Auto-Upload)

1. Ve a la pestaña **Vigilancia**.
2. Pulsa **Elegir carpeta** y selecciona tu carpeta de descargas (ej. `Download/Nebula`).
3. Organiza tus descargas en cualquiera de estas estructuras:
   - **Por obra + archivo ZIP/CBZ (recomendada):**
     ```
     Download/Nebula/Solo Leveling/Capitulo 1.cbz
     Download/Nebula/Solo Leveling/Cap 2.zip
     ```
   - **Por obra + subcarpeta de imágenes sueltas:**
     ```
     Download/Nebula/Solo Leveling/Capitulo 3/001.jpg
     Download/Nebula/Solo Leveling/Capitulo 3/002.jpg
     ```
   - **Archivo suelto en la raíz:**
     ```
     Download/Nebula/Solo Leveling - Cap 4.cbz
     ```
4. Activa el interruptor **Vigilancia automática**.
5. Elige la **frecuencia de escaneo** (15 min, 30 min, 1 h, 3 h o 6 h).
6. Opciones adicionales:
   - **Forzar documentos (<30 páginas)**: activado por defecto (idéntico al panel web) para evitar compresión de Telegram en capítulos cortos.
   - **Subir solo con Wi-Fi**: pausa las subidas si estás usando datos móviles.

### ¿Qué pasa si un archivo no coincide con ninguna obra?

El watcher lo añade a la **Cola de subidas** con estado **`Sin asignar`**. Solo tienes que pulsar **Asignar obra**, elegir la obra en el desplegable, confirmar el número de capítulo y pulsar **Encolar subida**.

### Respeto del límite de Telegram (20 msg/min) y reintentos

- La app guarda cada página subida en la base de datos local **Room**.
- Si alcanza el límite de 20 mensajes por minuto, el estado cambia a **`Pausa TG`**, espera los segundos necesarios y continúa automáticamente.
- Si Telegram responde `429 Too Many Requests`, respeta `retry_after`.
- Si pierdes conexión o se cierra la app a mitad del capítulo, al volver la red **reanuda desde la siguiente página pendiente** sin duplicar las ya enviadas.
- Si un archivo ya fue procesado no volverá a subirse nunca. Si quieres forzar un re-escaneo completo, pulsa **Re-escanear todo** junto al registro de actividad.

---

## 5. Tienda y Cofres

1. Ve a la pestaña **Tienda**.
2. Completa **Nombre**, **Tipo** (`Avatar` o `Marco`), **Rareza**, **Precio** y **Probabilidad (%)**.
3. Si el tipo es **Avatar**, pulsa **Subir imagen del avatar** para subirla a Telegram.
4. Pulsa **Guardar Ítem en el Cofre**.
5. Puedes eliminar ítems existentes con el icono de papelera.

---

## 6. Solución rápida de problemas

| Problema | Solución |
| --- | --- |
| *"No tienes permisos de administrador"* | Verifica que el correo pertenezca al mismo UID configurado en `Admin UID permitido` (en Ajustes). |
| *"Permiso de carpeta perdido"* | Ve a **Vigilancia → Elegir carpeta** y vuelve a seleccionar tu carpeta. |
| La app no escanea cuando cierro todo | Revisa [PERMISOS.md](./PERMISOS.md) y desactiva la optimización de batería para Nébula Admin. |
| Error subiendo a Telegram | Entra en **Ajustes** y pulsa **Probar conexión con Telegram** para validar tu Bot Token y revisa el `Chat ID` (`-100...`). |
| Error en Autocompletar IA | Comprueba que hayas configurado tu `GROQ_API_KEY` en **Ajustes**. |
