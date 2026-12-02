-- =============================================================================
-- V11: Electivas complementarias numeradas (ELE-COMPLEMENTARIA-I..VI, 3 créditos)
--      y soporte para múltiples electivas profesionales en un mismo espacio ELE-PROF-*
-- =============================================================================

-- 1. Quitar el índice único 1-a-1 por espacio de la malla para permitir que un
--    mismo espacio ELE-PROF-* tenga varias electivas profesionales programadas.
DROP INDEX IF EXISTS public.ux_cursos_programacion_espacio;

-- 2. Crear espacios numerados ELE-COMPLEMENTARIA-I..VI con 3 créditos y 3.0 h/sem
--    para que una malla pueda tener varias electivas complementarias (p. ej. Sem 2 y Sem 5).
INSERT INTO public.asignaturas (
    code_course, name_course, credits, is_elective, es_complementaria, es_basica,
    codigo_unidad_academica, activo, horas_semanales
) VALUES
    ('ELE-COMPLEMENTARIA-I',   'Electiva Complementaria I',   3, TRUE, TRUE, FALSE, NULL, TRUE, 3.0),
    ('ELE-COMPLEMENTARIA-II',  'Electiva Complementaria II',  3, TRUE, TRUE, FALSE, NULL, TRUE, 3.0),
    ('ELE-COMPLEMENTARIA-III', 'Electiva Complementaria III', 3, TRUE, TRUE, FALSE, NULL, TRUE, 3.0),
    ('ELE-COMPLEMENTARIA-IV',  'Electiva Complementaria IV',  3, TRUE, TRUE, FALSE, NULL, TRUE, 3.0),
    ('ELE-COMPLEMENTARIA-V',   'Electiva Complementaria V',   3, TRUE, TRUE, FALSE, NULL, TRUE, 3.0),
    ('ELE-COMPLEMENTARIA-VI',  'Electiva Complementaria VI',  3, TRUE, TRUE, FALSE, NULL, TRUE, 3.0)
ON CONFLICT (code_course) DO UPDATE SET
    name_course       = EXCLUDED.name_course,
    credits           = EXCLUDED.credits,
    is_elective       = TRUE,
    es_complementaria = TRUE,
    activo            = TRUE,
    horas_semanales   = EXCLUDED.horas_semanales;

-- 3. Actualizar el espacio heredado ELE-PROF-COMPLEMENTARIA a 3 créditos por compatibilidad
UPDATE public.asignaturas
SET credits = 3,
    horas_semanales = 3.0
WHERE code_course = 'ELE-PROF-COMPLEMENTARIA';
