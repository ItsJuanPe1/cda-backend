-- Agrega bandera de confirmación de revisión para cursos programados
-- Permite al administrador marcar como revisado un curso que requiere revisión
-- (por ejemplo, cursos fuera de malla o agregados manualmente).
ALTER TABLE public.cursos_programacion
    ADD COLUMN IF NOT EXISTS revision_confirmada BOOLEAN NOT NULL DEFAULT FALSE;
