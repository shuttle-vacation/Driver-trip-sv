# Driver Trip · Shuttle Vacation

Portal web independiente para conductores. Consulta servicios asignados, actualiza estados y comparte GPS con la API central.

## Despliegue
1. Publica este repositorio como sitio estático.
2. Asigna `drivertrip.shuttlevacation.com`.
3. En `assets/config.js`, configura `API_BASE_URL` con `https://api.shuttlevacation.com`.
4. Añade `https://drivertrip.shuttlevacation.com` a `CORS_ORIGINS` de la API.
5. Sirve por HTTPS. El GPS del navegador requiere contexto seguro.
6. Crea las cuentas desde Admin Trip. No compartas cuentas entre conductores.

## Aplicación instalable\nIncluye manifiesto PWA y service worker para instalar el panel desde un navegador compatible y conservar la interfaz básica en caché. Las operaciones y el GPS siguen requiriendo conexión con la API; no se guardan datos sensibles de servicios para uso offline.\n\n## Funciones
- Inicio y cierre de sesión individual.
- Consulta únicamente los servicios asignados al conductor autenticado.
- Actualización de estado y ETA.
- Compartir ubicación mientras el servicio está en una fase operativa.
- Actualización automática de servicios cada 15 segundos mediante HTTPS; no requiere WebSockets.

Las credenciales de sesión se mantienen en `sessionStorage` y se revocan al cerrar sesión.

## Controles operativos
El selector de estado muestra únicamente el estado actual y las transiciones permitidas por la API. La API vuelve a validar cada cambio; la interfaz no sustituye la autorización del servidor.


## Hostinger PHP/HTML deployment
This is a static browser application (HTML, CSS and JavaScript); it does not require Node.js or a PHP runtime process.
1. Create the subdomain in Hostinger hPanel and assign its document root.
2. Deploy this repository's contents to that document root using **Sitio web PHP/HTML**.
3. Keep `assets/config.js` pointed at `https://api.shuttlevacation.com`.
4. Enable SSL/HTTPS for the subdomain. Driver Trip requires HTTPS for browser GPS.
5. Verify the home page, static assets and API connectivity after the API is configured.
6. Do not place admin API tokens or driver credentials in repository files. Admin token is entered at login; driver accounts are created from Admin Trip.

The application polls the central API every 15 seconds; no Node.js process or WebSocket service is required.

## Native Android Driver Trip

A native Android client is included under `android/`. It authenticates each driver against the same production API, loads only that driver's assigned active trips, supports the existing permitted status transitions, and can run an Android location foreground service with a persistent notification.

### Build
GitHub Actions builds a debug APK on changes to `android/` and publishes it as the `driver-trip-debug-apk` workflow artifact. The app uses the original Shuttle Vacation isologo for its launcher icon and connects to `https://api.shuttlevacation.com`.

### GPS behavior and limitations
- The driver must sign in, explicitly start GPS, and grant Android location permission.
- The foreground service requests GPS/network provider updates and sends coordinates to `POST /api/driver/location` approximately once per minute when Android supplies a fresh fix.
- The API only stores coordinates for assigned non-terminal trips within the existing seven-hour tracking window.
- Android displays an ongoing notification while location sharing is active.
- This is not an unconditional guarantee: users can force-stop the app, revoke permissions, disable location, lose connectivity, or have manufacturer battery controls terminate services. Drivers should exempt Driver Trip from battery optimization where available and verify the persistent notification before departure.
- Background location is not silently enabled or requested. Start the location service while the app is visible and permissions are granted.
- A debug APK is for testing, not Play Store distribution. A signed release requires a protected signing key and release configuration.
