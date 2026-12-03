# Shuttle Vacation Driver Trip — Android

Proyecto Android nativo que aloja la interfaz web de Driver Trip y mantiene el seguimiento GPS en un servicio de ubicación en primer plano.

## Abrir y compilar
1. Abrir la carpeta `android/` en Android Studio (Hedgehog o posterior).
2. Instalar Android SDK Platform 35 y JDK 17.
3. Sincronizar Gradle y compilar la variante `debug`.
4. Instalar el APK en el dispositivo del conductor y conceder ubicación precisa y notificaciones.

## Comportamiento
- La interfaz se carga desde https://drivertrip.shuttlevacation.com/.
- El botón GPS solicita permisos y arranca `BackgroundLocationService`.
- Android mantiene una notificación persistente mientras el servicio obtiene ubicación cada ~30 segundos y la envía a `/api/driver/location`.
- Al detener GPS o cerrar sesión desde la interfaz se detiene el servicio.

## Requisitos de validación antes de distribuir
- Confirmar el dominio Driver Trip y el contrato real de respuesta de `/api/driver/location`.
- Probar Android 10–15, permisos denegados, ahorro de batería, pérdida de red, GPS desactivado y token vencido.
- Verificar que el fabricante no mate el servicio y documentar la configuración de batería por modelo.
- Probar que los errores HTTP detengan el servicio de forma adecuada y que la notificación sea visible.
- Este prototipo no tiene cola offline ni reintento de ubicaciones. No se debe considerar producción hasta completar esas pruebas.

## Nota de privacidad
El servicio comparte coordenadas mientras el conductor lo activa y mantiene una notificación visible. Detenerlo desde Driver Trip detiene el seguimiento.
