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
| GET | `/api/v1/costs?range=today\|7d\|30d` | pestaña **Costes**: gasto del mes y previsión, coste por día/acción/modelo/usuario, caché de prompts y topes |
| GET | `/api/v1/prompts?range=today\|7d\|30d` | pestaña **Prompts**: rendimiento por versión de prompt, escalado Haiku→Sonnet, configuración de acciones y versiones (nunca el texto) |
| GET | `/api/v1/users?range=today\|7d\|30d` | pestaña **Usuarios**: cuentas, activos, altas, embudo, uso de funciones, IA del total y tabla de usuarios (correo enmascarado; nunca chats, fotos ni notas) |
| GET | `/api/v1/foods` | pestaña **Alimentos**: catálogo, traducción, fuentes, cargas, uso, más usados, códigos de barras y cobertura (los alimentos propios de usuarios solo se cuentan) |
| GET | `/api/v1/workouts?range=today\|7d\|30d` (por defecto 30d) | pestaña **Entrenos**: entrenos 7 d (y los 7 anteriores), personas que entrenan, duración media, 8 semanas por tipo, tipos, intensidad, origen (Hevy/manual/…, % con kcal reales), rutinas (`available:false` hasta que exista su tabla) y una fila por persona con racha en semanas y estado (`constante`, `retomando`, `sin_entrenos`). Solo tipo, fecha, duración, intensidad, kcal y origen: **nunca ejercicios, pesos ni notas**; correo enmascarado |
| GET | `/api/v1/users/{id}/workouts` | bloque de entrenos de la ficha: total, 7 d, esta semana, 30 d, racha, duración media, tipos, intensidad y origen principales, 8 semanas y los 10 últimos (tipo, duración, intensidad, kcal y si son reales) |
| GET | `/api/v1/users/{id}` | ficha de una persona: cuenta, actividad en recuentos, sesiones abiertas y uso de IA con sus topes |
| GET | `/api/v1/retention` · `/quality?range` · `/alerts` · `/infra` | pestañas **Retención**, **Calidad de la IA**, **Alertas** (avisos por correo aún sin conectar) e **Infraestructura** (tamaño de Neon; los costes de Neon y Vercel necesitan una clave de lectura) |
| PUT | `/api/v1/settings/users/{id}/limits` | tope propio de una persona (vacío = el de por defecto) |
| GET | `/api/v1/settings` | pestaña **Ajustes**: acciones, topes, prompts, modelos y acceso (lectura) |
| GET · POST · DELETE | `/api/v1/invites` | invitaciones de Fuel: listar, crear (rol usuario o tester, usos y caducidad) y revocar. **Pasan por fuel-api** (`FUEL_API_URL` + `FUEL_API_ADMIN_KEY`, cabecera `X-Admin-Key`); el panel no escribe en la base y no ve ni guarda contraseñas: la persona elige la suya con el enlace de alta |
| PUT | `/api/v1/settings/limits` · `/actions/{key}` · `/users/{id}/block` | cambiar topes por defecto, tope diario o pausa de una acción, y pausar la IA a un usuario. **Pasan por el admin de fuel-llm** (`FUEL_LLM_URL` + `FUEL_LLM_ADMIN_KEY`); el panel no escribe nunca en la base, y deja en el log quién, cuándo y valor anterior/nuevo |

Los «días» son los de `Europe/Madrid`, no los de UTC.

## Variables de entorno

Los topes de gasto y de uso ya no son variables de entorno: se leen de `fuel_llm.llm_limits` (tabla de fuel-llm, V10) y se cambian desde Ajustes.

Ver `.env.example` (los `.env.<entorno>` con valores reales nunca se suben; guía de producción en [DESPLIEGUE.md](DESPLIEGUE.md)). En local, copia a `.env.<entorno>` (no se sube a git).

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
