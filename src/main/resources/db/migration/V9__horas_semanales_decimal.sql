-- =============================================================================
-- V9: Soportar intensidades horarias semanales con decimales (ej. 4.5, 4.8, 5.5)
-- =============================================================================

ALTER TABLE public.asignaturas
    DROP CONSTRAINT IF EXISTS ck_asignaturas_horas;

ALTER TABLE public.asignaturas
    ALTER COLUMN horas_semanales TYPE NUMERIC(4,1)
    USING horas_semanales::NUMERIC(4,1);

ALTER TABLE public.asignaturas
    ADD CONSTRAINT ck_asignaturas_horas
    CHECK (horas_semanales IS NULL OR (horas_semanales >= 0 AND horas_semanales <= 20));
