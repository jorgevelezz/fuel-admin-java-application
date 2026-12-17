# fuel-admin

Backend ligero del panel de admin de Fuel (Spring Boot 3.5, Java 17). **Solo lectura**: consulta la misma base de
Neon que `fuel-api` y `fuel-llm-manager` (schemas `fuel_api` y `fuel_llm`) con un usuario que solo tiene `SELECT`,
y nunca pasa por `fuel-api`. No usa Flyway ni JPA. Nunca devuelve chats, fotos ni notas: solo recuentos y métricas.

La web está en `fuel-admin-web-angular-application`.

## Acceso

`POST /api/v1/auth/login` comprueba la contraseña contra el hash que guarda `fuel-api` y solo deja entrar si el
correo está en `FUEL_ADMIN_EMAILS` **y** la cuenta tiene rol `admin` y está activa. Devuelve un JWT de 8 h
(sin refresh token: no puede escribir en la base). Todo lo demás exige ese token.

## Endpoints

| Método | Ruta | Qué devuelve |
| --- | --- | --- |
| GET | `/api/health` | estado del propio servicio (público) |
| POST | `/api/v1/auth/login` | token del panel |
| GET | `/api/v1/now?range=today\|7d\|30d` | pestaña **Ahora**: KPIs, llamadas por hora/día, últimas llamadas, actividad y estado de servicios |
| GET | `/api/v1/errors?range=today\|7d\|30d` | pestaña **Errores**: errores de IA por código y día, recientes con request_id, latencia por acción y bandeja (comentarios nuevos, códigos de barras sin resolver) |

Los «días» son los de `Europe/Madrid`, no los de UTC.

## Variables de entorno

Ver `.env.example`. En local, copia a `.env.<entorno>` (no se sube a git).

## Tests

```powershell
$env:JAVA_TOOL_OPTIONS = '-Djdk.net.unixdomain.tmpdir=C:\ruta\corta'   # solo si Java 17 no abre el socket en %TEMP% (Windows)
.\mvnw test
```

Usan un Postgres 16 real embebido (sin Docker) con el esquema mínimo de `fuel_api` y `fuel_llm` en
`src/test/resources/schema-test.sql`.

## Usuario de solo lectura en Neon

```sql
CREATE ROLE fuel_admin_ro LOGIN PASSWORD '...';
GRANT USAGE ON SCHEMA fuel_api, fuel_llm TO fuel_admin_ro;
GRANT SELECT ON ALL TABLES IN SCHEMA fuel_api, fuel_llm TO fuel_admin_ro;
ALTER DEFAULT PRIVILEGES IN SCHEMA fuel_api, fuel_llm GRANT SELECT ON TABLES TO fuel_admin_ro;
```
