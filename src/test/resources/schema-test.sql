-- Esquema mínimo de fuel_api y fuel_llm (solo las columnas que lee el panel), copiado de las migraciones reales.
DROP SCHEMA IF EXISTS fuel_api CASCADE;
DROP SCHEMA IF EXISTS fuel_llm CASCADE;
CREATE SCHEMA fuel_api;
CREATE SCHEMA fuel_llm;

CREATE TABLE fuel_api.app_user (
    id uuid PRIMARY KEY, email text NOT NULL, password_hash text,
    role text NOT NULL DEFAULT 'user', status text NOT NULL DEFAULT 'active');
CREATE TABLE fuel_api.meal_analysis (
    id uuid PRIMARY KEY, user_id uuid NOT NULL, mode text NOT NULL, rounds smallint NOT NULL DEFAULT 1, created_at timestamptz NOT NULL DEFAULT now());
CREATE TABLE fuel_api.meal (
    id uuid PRIMARY KEY, user_id uuid NOT NULL, date date NOT NULL, source text NOT NULL DEFAULT 'manual',
    deleted_at timestamptz);
CREATE TABLE fuel_api.workout (
    id uuid PRIMARY KEY, user_id uuid NOT NULL, date date NOT NULL, deleted_at timestamptz);
CREATE TABLE fuel_api.weight_entry (
    user_id uuid NOT NULL, date date NOT NULL, PRIMARY KEY (user_id, date));
CREATE TABLE fuel_api.ai_request (
    id uuid PRIMARY KEY, kind text NOT NULL DEFAULT 'chat', action text, status text NOT NULL,
    error_code text, request_id text, created_at timestamptz NOT NULL DEFAULT now());
CREATE TABLE fuel_api.feedback (
    id uuid PRIMARY KEY, kind text NOT NULL, status text NOT NULL DEFAULT 'nuevo');
CREATE TABLE fuel_api.barcode_miss (
    barcode text PRIMARY KEY, resolved_at timestamptz);
CREATE TABLE fuel_llm.llm_call (
    id uuid PRIMARY KEY, user_id uuid, action_key text NOT NULL, model_name text,
    latency_ms integer, cost_usd numeric(12,6) NOT NULL DEFAULT 0, status text NOT NULL,
    created_at timestamptz NOT NULL DEFAULT now());
