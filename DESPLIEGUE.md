# Desplegar el panel de admin en producción

Producción = backends en **Vercel** (contenedor) y web en **Render** (sitio estático), cada uno con su rama de Neon.
El panel tiene dos piezas nuevas: este backend (`fuel-admin`) y la web (`fuel-admin-web-angular-application`).

## Antes de empezar (una sola vez, en Neon, rama de PRODUCCIÓN)

1. **Usuario de solo lectura.** En el SQL Editor de la rama de producción, conectado como el dueño de las tablas
   (el mismo usuario que usa Flyway), ejecuta:

   ```sql
   CREATE ROLE fuel_admin_ro LOGIN PASSWORD '<contraseña-larga-aleatoria>';
   GRANT USAGE ON SCHEMA fuel_api, fuel_llm TO fuel_admin_ro;
   GRANT SELECT ON ALL TABLES IN SCHEMA fuel_api, fuel_llm TO fuel_admin_ro;
   -- para las tablas que creen migraciones futuras (FOR ROLE = el usuario que ejecuta Flyway):
   ALTER DEFAULT PRIVILEGES FOR ROLE <usuario-dueño> IN SCHEMA fuel_api, fuel_llm GRANT SELECT ON TABLES TO fuel_admin_ro;
   ```

   Comprueba que es de solo lectura: conectado como `fuel_admin_ro`, `DELETE FROM fuel_api.meal;` debe dar `permission denied`.
2. **Tu cuenta admin.** En producción tu usuario debe tener `role = 'admin'` y estar activo en `fuel_api.app_user`.
   Se entra con el mismo correo y contraseña que en la app, y el correo debe estar en `FUEL_ADMIN_EMAILS`.

## Orden de despliegue

1. **fuel-llm-manager a producción primero (trae la migración V10).** El panel lee `fuel_llm.llm_limits`; sin ella
   Costes, Usuarios y Ajustes darían error. Mergea `sta` → `main` del llm-manager (lo haces tú) y espera a que arranque:
   Flyway aplica la **V10** por el host **directo** (sin `-pooler`, `LLM_DB_FLYWAY_URL`). Ojo: el merge lleva todo lo
   que haya en `sta` de ese repo, no solo la V10. Comprueba en Runtime Logs de Vercel que arrancó y que
   `/api/warmup` responde (Vercel marca «Ready» antes de que arranque la JVM).
   - La V10 crea la fila con 25 $ global, 3 $ por usuario y 60 llamadas al día. Si en producción usabas otros valores
     por variable de entorno (`LLM_*`), cámbialos después desde Ajustes (o con `PUT /api/v1/admin/limits`).
2. **Backend del panel en Vercel.** Proyecto nuevo desde el repo `fuel-admin-java-application`, rama `main`, runtime de
   contenedor (usa el `Dockerfile`; el puerto lo da `PORT`). Variables (los valores no se guardan en git; ponlos a mano en Vercel):
   `DB_URL`, `DB_USER` (`fuel_admin_ro`), `DB_PASSWORD`, `DB_POOL_SIZE`, `FUEL_ADMIN_JWT_SECRET`, `FUEL_ADMIN_EMAILS`,
   `FUEL_ADMIN_CORS_ORIGINS`, `FUEL_API_HEALTH_URL`, `FUEL_LLM_HEALTH_URL`, `FUEL_LLM_URL`, `FUEL_LLM_ADMIN_KEY`, y para **Invitaciones**: `FUEL_API_URL` (URL de fuel-api), `FUEL_API_ADMIN_KEY` (= `FUEL_SERVICE_ADMIN_KEY` de fuel-api, 32+ caracteres) y `FUEL_WEB_URL` (la web de Fuel, para armar el enlace de alta).
   - `DB_URL`: host **directo** de Neon (es lo que se ha probado). Si se agotaran las conexiones, prueba el host `-pooler`:
     el panel califica todas las tablas con su schema, así que no le afecta el problema de `search_path`.
   - `FUEL_ADMIN_JWT_SECRET`: nuevo, aleatorio, mínimo 32 caracteres.
   - `FUEL_LLM_ADMIN_KEY` = el `LLM_ADMIN_KEY` de fuel-llm en producción. **Con esta clave puesta, los cambios de
     Ajustes se aplican de verdad en producción.** Sin ella (o sin `FUEL_LLM_URL`) el panel solo lee, y Ajustes lo avisa.
   - Anota la URL que te dé Vercel.
3. **Web del panel en Render.** En `src/environments/environment.ts` (producción) pon `apiUrl` con la URL del paso 2
   y súbelo a `main`. En Render: New → Blueprint con `render.yaml` del repo web (crea `fuel-admin-web` desde `main`;
   el sitio de `sta` puedes no crearlo). Anota la URL de Render.
4. **CORS.** Vuelve al backend en Vercel y pon `FUEL_ADMIN_CORS_ORIGINS` = la URL exacta de la web, **sin barra final**;
   redespliega.
5. **Comprobar.** `https://<backend-del-panel>/api/health` → `UP`. Abre la web, entra con tu correo y revisa las siete
   pestañas. Si alguna da 500, mira Runtime Logs del backend del panel (lo más probable: falta un permiso `SELECT`,
   la V10 sin aplicar, o `FUEL_ADMIN_EMAILS`/rol).

## Probarlo solo contra producción, sin desplegar nada

Mientras decides, puedes usar el panel en tu PC contra la base de producción (solo lectura):

```powershell
Copy-Item fuel-admin-java-application\.env.example fuel-admin-java-application\.env.pro   # y rellénalo con los valores de producción (.env.* no se sube a git)
.\fuel-admin-local.ps1 -Entorno pro
```

Pide que la V10 ya esté aplicada en producción (paso 1) y que exista `fuel_admin_ro`. Deja `FUEL_LLM_ADMIN_KEY` vacío si solo
quieres mirar, y la web local abre en http://localhost:4300 (pon `FUEL_ADMIN_CORS_ORIGINS=http://localhost:4300`).

## Después

- Las URLs de `environment.sta.ts` y `render.yaml` de `sta` solo hacen falta si vas a tener pre-producción del panel.
- Rotar el `FUEL_ADMIN_JWT_SECRET` cierra todas las sesiones del panel (caducan solas a las 8 h).
