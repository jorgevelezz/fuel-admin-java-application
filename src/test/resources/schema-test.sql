-- Esquema mínimo de fuel_api y fuel_llm (solo las columnas que lee el panel), copiado de las migraciones reales.
DROP SCHEMA IF EXISTS fuel_api CASCADE;
DROP SCHEMA IF EXISTS fuel_llm CASCADE;
CREATE SCHEMA fuel_api;
CREATE SCHEMA fuel_llm;

CREATE TABLE fuel_api.app_user (
    id uuid PRIMARY KEY, email text NOT NULL, display_name text, password_hash text,
    role text NOT NULL DEFAULT 'user', status text NOT NULL DEFAULT 'active',
    last_login_at timestamptz, created_at timestamptz NOT NULL DEFAULT now(), deleted_at timestamptz);
CREATE TABLE fuel_api.meal_analysis (
    id uuid PRIMARY KEY, user_id uuid NOT NULL, mode text NOT NULL, rounds smallint NOT NULL DEFAULT 1, created_at timestamptz NOT NULL DEFAULT now());
CREATE TABLE fuel_api.meal (
    id uuid PRIMARY KEY, user_id uuid NOT NULL, date date NOT NULL, source text NOT NULL DEFAULT 'manual', analysis_id uuid,
    deleted_at timestamptz, created_at timestamptz NOT NULL DEFAULT now());
CREATE TABLE fuel_api.workout (
    id uuid PRIMARY KEY, user_id uuid NOT NULL, date date NOT NULL, deleted_at timestamptz,
    type text, intensity text, duration_min integer, kcal integer, kcal_source text, source text,
    note text, exercises jsonb, lifts jsonb, created_at timestamptz NOT NULL DEFAULT now());
CREATE TABLE fuel_api.weight_entry (
    user_id uuid NOT NULL, date date NOT NULL, PRIMARY KEY (user_id, date));
CREATE TABLE fuel_api.ai_request (
    id uuid PRIMARY KEY, user_id uuid, kind text NOT NULL DEFAULT 'chat', action text, status text NOT NULL,
    error_code text, request_id text, created_at timestamptz NOT NULL DEFAULT now());
CREATE TABLE fuel_api.feedback (
    id uuid PRIMARY KEY, user_id uuid, kind text NOT NULL, message text NOT NULL DEFAULT '', screen text, app_version text, device text,
    status text NOT NULL DEFAULT 'nuevo', created_at timestamptz NOT NULL DEFAULT now());
CREATE TABLE fuel_api.barcode_miss (
    barcode text PRIMARY KEY, reason text NOT NULL DEFAULT 'no_existe', resolved_at timestamptz, times integer NOT NULL DEFAULT 1,
    off_name text, off_brand text, first_seen timestamptz NOT NULL DEFAULT now(), last_seen timestamptz NOT NULL DEFAULT now());
CREATE TABLE fuel_llm.llm_call (
    id uuid PRIMARY KEY, user_id uuid, action_key text NOT NULL, model_name text,
    input_tokens integer NOT NULL DEFAULT 0, output_tokens integer NOT NULL DEFAULT 0, cache_read_tokens integer NOT NULL DEFAULT 0,
    latency_ms integer, cost_usd numeric(12,6) NOT NULL DEFAULT 0, status text NOT NULL,
    created_at timestamptz NOT NULL DEFAULT now());
CREATE TABLE fuel_llm.llm_user_limit (
    user_id uuid PRIMARY KEY, monthly_usd numeric(10,4), daily_calls integer, blocked boolean NOT NULL DEFAULT false, blocked_reason text);
CREATE TABLE fuel_llm.llm_model (id text PRIMARY KEY, model_name text NOT NULL, input_usd_mtok numeric, output_usd_mtok numeric,
    cache_read_usd_mtok numeric, supports_images boolean NOT NULL DEFAULT true, enabled boolean NOT NULL DEFAULT true);
CREATE TABLE fuel_llm.llm_action (key text PRIMARY KEY, daily_per_user integer, enabled boolean NOT NULL DEFAULT true,
    model_id text REFERENCES fuel_llm.llm_model(id), fallback_model_id text, escalate_model_id text, escalate_field text,
    escalate_values text[], max_tokens integer NOT NULL DEFAULT 1000, effort text, system_job boolean NOT NULL DEFAULT false);
CREATE TABLE fuel_llm.llm_prompt (id serial PRIMARY KEY, action_key text NOT NULL, version integer NOT NULL, active boolean NOT NULL DEFAULT false, note text,
    created_at timestamptz NOT NULL DEFAULT now());
ALTER TABLE fuel_llm.llm_call ADD COLUMN prompt_version integer;
CREATE TABLE fuel_llm.llm_limits (
    id smallint PRIMARY KEY, global_monthly_usd numeric(10,2) NOT NULL, default_monthly_usd numeric(10,4) NOT NULL,
    default_daily_calls integer NOT NULL, updated_at timestamptz NOT NULL DEFAULT now());
INSERT INTO fuel_llm.llm_limits VALUES (1, 25.00, 3.00, 60);
CREATE TABLE fuel_api.goal (id uuid PRIMARY KEY DEFAULT gen_random_uuid(), user_id uuid NOT NULL, goal text NOT NULL, valid_to date);
CREATE TABLE fuel_api.invite_code (code text PRIMARY KEY, max_uses integer NOT NULL DEFAULT 1, used_count integer NOT NULL DEFAULT 0, expires_at timestamptz);
CREATE TABLE fuel_api.chat_conversation (id uuid PRIMARY KEY, user_id uuid NOT NULL);
CREATE TABLE fuel_api.chat_message (id uuid PRIMARY KEY DEFAULT gen_random_uuid(), conversation_id uuid NOT NULL, role text NOT NULL);
CREATE TABLE fuel_api.saved_dish (id uuid PRIMARY KEY DEFAULT gen_random_uuid(), user_id uuid NOT NULL);
CREATE TABLE fuel_api.fasting_session (id uuid PRIMARY KEY DEFAULT gen_random_uuid(), user_id uuid NOT NULL);
CREATE TABLE fuel_api.meal_plan (user_id uuid PRIMARY KEY);
CREATE TABLE fuel_api.food (id uuid PRIMARY KEY DEFAULT gen_random_uuid(), source text NOT NULL, name_original text NOT NULL, name_es text,
    kcal numeric, fiber_g numeric, sugar_g numeric, salt_g numeric, barcode text, owner_user_id uuid);
CREATE TABLE fuel_api.food_catalog_file (name text PRIMARY KEY, sha256 text NOT NULL, rows integer NOT NULL, loaded_at timestamptz NOT NULL DEFAULT now());
CREATE TABLE fuel_api.user_food_use (user_id uuid NOT NULL, food_id uuid NOT NULL, times integer NOT NULL DEFAULT 1, PRIMARY KEY (user_id, food_id));
CREATE TABLE fuel_api.meal_item (id uuid PRIMARY KEY DEFAULT gen_random_uuid(), meal_id uuid NOT NULL, food_id uuid);
CREATE TABLE fuel_api.refresh_token (id uuid PRIMARY KEY DEFAULT gen_random_uuid(), user_id uuid NOT NULL, expires_at timestamptz NOT NULL, revoked_at timestamptz);
