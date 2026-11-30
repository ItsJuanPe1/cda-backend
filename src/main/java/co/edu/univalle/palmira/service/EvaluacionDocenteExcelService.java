package co.edu.univalle.palmira.service;

import co.edu.univalle.palmira.dto.EvaluacionDocenteDto;
import co.edu.univalle.palmira.exception.BadRequestException;
import co.edu.univalle.palmira.model.entity.Asignatura;
import co.edu.univalle.palmira.model.entity.Docente;
import co.edu.univalle.palmira.model.entity.EvaluacionDocente;
import co.edu.univalle.palmira.model.entity.PeriodoAcademico;
import co.edu.univalle.palmira.repository.AsignaturaRepository;
import co.edu.univalle.palmira.repository.DocenteRepository;
import co.edu.univalle.palmira.repository.EvaluacionDocenteRepository;
import co.edu.univalle.palmira.repository.PeriodoAcademicoRepository;
import org.apache.poi.ss.usermodel.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.io.InputStream;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.*;

/**
 * Servicio para la carga masiva de calificaciones docentes desde un archivo Excel (.xlsx / .xls).
 * <p>
 * Formato esperado de columnas:
 * <ol>
 *   <li>Número de identificación (cédula del docente)</li>
 *   <li>Nombre del docente</li>
 *   <li>Código de la asignatura</li>
 *   <li>Grupo</li>
 *   <li>Nombre de la asignatura</li>
 *   <li>Calificación (0 a 5; vacío o 0 se interpreta como "No evaluado")</li>
 * </ol>
 * Si un mismo docente dictó la misma asignatura en varios grupos, se calcula el promedio
 * de las calificaciones válidas (&gt; 0). Si todas las filas están vacías o en 0, se guarda
 * como 0.00 y se etiqueta como "No evaluado".
 * </p>
 */
@Service
public class EvaluacionDocenteExcelService {

    public static final String ETIQUETA_NO_EVALUADO = "No evaluado";
    private static final BigDecimal CINCO = BigDecimal.valueOf(5);

    private final DocenteRepository docenteRepository;
    private final AsignaturaRepository asignaturaRepository;
    private final PeriodoAcademicoRepository periodoAcademicoRepository;
    private final EvaluacionDocenteRepository evaluacionDocenteRepository;

    @Autowired
    public EvaluacionDocenteExcelService(
            DocenteRepository docenteRepository,
            AsignaturaRepository asignaturaRepository,
            PeriodoAcademicoRepository periodoAcademicoRepository,
            EvaluacionDocenteRepository evaluacionDocenteRepository) {
        this.docenteRepository = docenteRepository;
        this.asignaturaRepository = asignaturaRepository;
        this.periodoAcademicoRepository = periodoAcademicoRepository;
        this.evaluacionDocenteRepository = evaluacionDocenteRepository;
    }

    /**
     * Importa las calificaciones docentes desde un archivo Excel subido vía HTTP.
     *
     * @param periodoId identificador del período activo en Asignación Docente
     * @param file      archivo Excel (.xlsx o .xls)
     * @return resumen detallado de la importación
     */
    @Transactional
    public EvaluacionDocenteDto.ImportacionExcelResponse importar(Long periodoId, MultipartFile file) {
        if (file == null || file.isEmpty()) {
            throw new BadRequestException("Debe seleccionar un archivo CSV con las calificaciones docentes");
        }
        String nombreArchivo = file.getOriginalFilename() != null ? file.getOriginalFilename().toLowerCase(Locale.ROOT) : "";
        boolean esCsv = nombreArchivo.endsWith(".csv");
        boolean esExcel = nombreArchivo.endsWith(".xlsx") || nombreArchivo.endsWith(".xls");
        if (!esCsv && !esExcel) {
            throw new BadRequestException("El archivo debe ser un CSV válido (.csv)");
        }
        try (InputStream is = file.getInputStream()) {
            return esCsv ? importarDesdeCsvStream(periodoId, is) : importarDesdeStream(periodoId, is);
        } catch (IOException ex) {
            throw new BadRequestException("No se pudo leer el archivo: " + ex.getMessage());
        }
    }

    /**
     * Procesa un archivo CSV (separado por coma o punto y coma) con las mismas 6 columnas:
     * 1. Número de identificación, 2. Nombre, 3. Código, 4. Grupo, 5. Nombre de asignatura, 6. Calificación.
     */
    @Transactional
    public EvaluacionDocenteDto.ImportacionExcelResponse importarDesdeCsvStream(Long periodoId, InputStream inputStream) {
        if (periodoId == null) {
            throw new BadRequestException("El período académico es obligatorio");
        }
        PeriodoAcademico actual = periodoAcademicoRepository.findById(periodoId)
                .orElseThrow(() -> new BadRequestException("El período académico no existe"));

        PeriodoAcademico periodoDestino = periodoAcademicoRepository.findAllByOrderByFechaInicioSemestreDesc()
                .stream()
                .filter(p -> p.getFechaInicioSemestre() != null
                        && actual.getFechaInicioSemestre() != null
                        && p.getFechaInicioSemestre().isBefore(actual.getFechaInicioSemestre()))
                .findFirst()
                .orElse(actual);

        List<String> errores = new ArrayList<>();
        Map<ClaveGrupo, Acumulador> acumulados = new LinkedHashMap<>();
        int totalFilasLeidas = 0;

        try (java.io.BufferedReader reader = new java.io.BufferedReader(
                new java.io.InputStreamReader(inputStream, java.nio.charset.StandardCharsets.UTF_8))) {
            String linea;
            int numFila = 0;
            Character separador = null;
            while ((linea = reader.readLine()) != null) {
                numFila++;
                if (numFila == 1 && linea.startsWith("\uFEFF")) {
                    linea = linea.substring(1);
                }
                if (linea.isBlank()) continue;
                if (separador == null) {
                    long comas = linea.chars().filter(ch -> ch == ',').count();
                    long puntosComa = linea.chars().filter(ch -> ch == ';').count();
                    separador = (puntosComa > comas) ? ';' : ',';
                }
                List<String> cols = parseCsvLine(linea, separador);
                String col0 = cols.size() > 0 ? cols.get(0).trim().replaceAll("\\s+", "") : "";
                String col1 = cols.size() > 1 ? cols.get(1).trim() : "";
                String col2 = cols.size() > 2 ? cols.get(2).trim().toUpperCase(Locale.ROOT) : "";
                String col4 = cols.size() > 4 ? cols.get(4).trim() : "";
                String col5 = cols.size() > 5 ? cols.get(5).trim() : "";

                if (col0.isBlank() && col1.isBlank() && col2.isBlank() && col4.isBlank() && col5.isBlank()) {
                    continue;
                }
                if (esFilaCabecera(col0, col2, col5)) {
                    continue;
                }

                totalFilasLeidas++;
                if (col0.isBlank()) {
                    errores.add("Fila " + numFila + ": falta el número de identificación del docente.");
                    continue;
                }
                if (col2.isBlank()) {
                    errores.add("Fila " + numFila + ": falta el código de la asignatura.");
                    continue;
                }

                Optional<BigDecimal> califOpt;
                try {
                    califOpt = leerCalificacionTexto(col5);
                } catch (IllegalArgumentException ex) {
                    errores.add("Fila " + numFila + ": " + ex.getMessage());
                    continue;
                }

                ClaveGrupo clave = new ClaveGrupo(col0, col2);
                Acumulador acc = acumulados.computeIfAbsent(
                        clave, k -> new Acumulador(col0, col1, col2, col4));
                acc.totalGrupos++;
                califOpt.ifPresent(acc.calificacionesPositivas::add);
            }
        } catch (BadRequestException ex) {
            throw ex;
        } catch (Exception ex) {
            throw new BadRequestException("Error al procesar el archivo CSV: " + ex.getMessage());
        }

        if (totalFilasLeidas == 0) {
            throw new BadRequestException("El archivo CSV no contiene filas con datos para importar");
        }

        return persistirAcumulados(periodoDestino, totalFilasLeidas, acumulados, errores);
    }

    private static List<String> parseCsvLine(String linea, char sep) {
        List<String> out = new ArrayList<>();
        StringBuilder sb = new StringBuilder();
        boolean enComillas = false;
        for (int i = 0; i < linea.length(); i++) {
            char c = linea.charAt(i);
            if (c == '"') {
                if (enComillas && i + 1 < linea.length() && linea.charAt(i + 1) == '"') {
                    sb.append('"');
                    i++;
                } else {
                    enComillas = !enComillas;
                }
            } else if (c == sep && !enComillas) {
                out.add(sb.toString());
                sb.setLength(0);
            } else {
                sb.append(c);
            }
        }
        out.add(sb.toString());
        return out;
    }

    private static Optional<BigDecimal> leerCalificacionTexto(String textoRaw) {
        String texto = textoRaw == null ? "" : textoRaw.trim();
        if (texto.isEmpty()
                || texto.equalsIgnoreCase("no evaluado")
                || texto.equalsIgnoreCase("sin evaluar")
                || texto.equalsIgnoreCase("n/a")
                || texto.equals("-")) {
            return Optional.empty();
        }
        BigDecimal valor;
        try {
            valor = new BigDecimal(texto.replace(',', '.'));
        } catch (NumberFormatException ex) {
            throw new IllegalArgumentException("calificación inválida ('" + texto + "').");
        }
        if (valor.compareTo(BigDecimal.ZERO) < 0 || valor.compareTo(CINCO) > 0) {
            throw new IllegalArgumentException("la calificación (" + valor.toPlainString() + ") debe estar entre 0 y 5.");
        }
        if (valor.compareTo(BigDecimal.ZERO) == 0) {
            return Optional.empty();
        }
        return Optional.of(valor);
    }

    /**
     * Revierte/elimina todas las evaluaciones registradas para un período específico.
     */
    @Transactional
    public long eliminarEvaluacionesDePeriodo(Long periodoId) {
        if (periodoId == null) {
            throw new BadRequestException("El período académico es obligatorio");
        }
        return evaluacionDocenteRepository.deleteByPeriodoId(periodoId);
    }

    /**
     * Procesa el flujo de entrada de un libro Excel, agrupa por docente y asignatura,
     * promedia múltiples grupos y persiste las evaluaciones en la base de datos.
     */
    @Transactional
    public EvaluacionDocenteDto.ImportacionExcelResponse importarDesdeStream(Long periodoId, InputStream inputStream) {
        if (periodoId == null) {
            throw new BadRequestException("El período académico es obligatorio");
        }
        PeriodoAcademico actual = periodoAcademicoRepository.findById(periodoId)
                .orElseThrow(() -> new BadRequestException("El período académico no existe"));

        // Las evaluaciones previas se guardan en el período inmediatamente anterior al activo
        // para que la consulta de historial en Asignación Docente las muestre automáticamente.
        PeriodoAcademico periodoDestino = periodoAcademicoRepository.findAllByOrderByFechaInicioSemestreDesc()
                .stream()
                .filter(p -> p.getFechaInicioSemestre() != null
                        && actual.getFechaInicioSemestre() != null
                        && p.getFechaInicioSemestre().isBefore(actual.getFechaInicioSemestre()))
                .findFirst()
                .orElse(actual);

        List<String> errores = new ArrayList<>();
        Map<ClaveGrupo, Acumulador> acumulados = new LinkedHashMap<>();
        int totalFilasLeidas = 0;

        try (Workbook workbook = WorkbookFactory.create(inputStream)) {
            if (workbook.getNumberOfSheets() == 0) {
                throw new BadRequestException("El archivo Excel no contiene hojas");
            }
            Sheet sheet = workbook.getSheetAt(0);
            DataFormatter formatter = new DataFormatter(Locale.US);

            for (Row row : sheet) {
                if (row == null || esFilaVacia(row, formatter)) {
                    continue;
                }
                String col0 = leerTextoIdentificador(row.getCell(0), formatter);
                String col2 = leerTextoCodigo(row.getCell(2), formatter);
                String col5Texto = formatter.formatCellValue(row.getCell(5)).trim();

                if (esFilaCabecera(col0, col2, col5Texto)) {
                    continue;
                }

                totalFilasLeidas++;
                int numFila = row.getRowNum() + 1;

                if (col0.isBlank()) {
                    errores.add("Fila " + numFila + ": falta el número de identificación del docente.");
                    continue;
                }
                if (col2.isBlank()) {
                    errores.add("Fila " + numFila + ": falta el código de la asignatura.");
                    continue;
                }

                String nombreExcel = formatter.formatCellValue(row.getCell(1)).trim();
                String asignaturaExcel = formatter.formatCellValue(row.getCell(4)).trim();

                Optional<BigDecimal> califOpt;
                try {
                    califOpt = leerCalificacion(row.getCell(5), formatter);
                } catch (IllegalArgumentException ex) {
                    errores.add("Fila " + numFila + ": " + ex.getMessage());
                    continue;
                }

                ClaveGrupo clave = new ClaveGrupo(col0, col2);
                Acumulador acc = acumulados.computeIfAbsent(
                        clave, k -> new Acumulador(col0, nombreExcel, col2, asignaturaExcel));
                acc.totalGrupos++;
                califOpt.ifPresent(acc.calificacionesPositivas::add);
            }
        } catch (BadRequestException ex) {
            throw ex;
        } catch (Exception ex) {
            throw new BadRequestException("Error al procesar el archivo Excel: " + ex.getMessage());
        }

        if (totalFilasLeidas == 0) {
            throw new BadRequestException("El archivo Excel no contiene filas con datos para importar");
        }

        return persistirAcumulados(periodoDestino, totalFilasLeidas, acumulados, errores);
    }

    private EvaluacionDocenteDto.ImportacionExcelResponse persistirAcumulados(
            PeriodoAcademico periodoDestino,
            int totalFilasLeidas,
            Map<ClaveGrupo, Acumulador> acumulados,
            List<String> errores) {
        // Precarga en lote (3 consultas totales en vez de ~3-4 por fila)
        List<Docente> todosDocentes = docenteRepository.findAll();
        boolean cacheDocentes = todosDocentes != null && !todosDocentes.isEmpty();
        Map<String, Docente> docentesPorDoc = new HashMap<>();
        if (cacheDocentes) {
            for (Docente d : todosDocentes) {
                if (d.getNumeroDocumento() == null) continue;
                String raw = d.getNumeroDocumento().trim();
                docentesPorDoc.putIfAbsent(raw, d);
                String digitos = raw.replaceAll("[.\\s,-]", "");
                if (!digitos.isBlank()) {
                    docentesPorDoc.putIfAbsent(digitos, d);
                }
            }
        }

        Set<String> codigosCursos = new LinkedHashSet<>();
        for (Acumulador acc : acumulados.values()) {
            if (acc.codeCourse != null && !acc.codeCourse.isBlank()) {
                codigosCursos.add(acc.codeCourse);
            }
        }
        List<Asignatura> asignaturasBatch = codigosCursos.isEmpty()
                ? List.of()
                : asignaturaRepository.findAllById(codigosCursos);
        boolean cacheAsignaturas = asignaturasBatch != null && !asignaturasBatch.isEmpty();
        Map<String, Asignatura> asignaturasPorCodigo = new HashMap<>();
        if (cacheAsignaturas) {
            for (Asignatura a : asignaturasBatch) {
                if (a.getCodeCourse() != null) {
                    asignaturasPorCodigo.put(a.getCodeCourse().toUpperCase(Locale.ROOT), a);
                }
            }
        }

        List<EvaluacionDocente> evaluacionesExistentes = evaluacionDocenteRepository.findAllByPeriodoId(periodoDestino.getId());
        boolean cacheEvaluaciones = evaluacionesExistentes != null;
        Map<String, EvaluacionDocente> evaluacionesPorClave = new HashMap<>();
        if (cacheEvaluaciones) {
            for (EvaluacionDocente ev : evaluacionesExistentes) {
                if (ev.getDocente() != null && ev.getAsignatura() != null) {
                    String k = ev.getDocente().getId() + "|" + ev.getAsignatura().getCodeCourse().toUpperCase(Locale.ROOT);
                    evaluacionesPorClave.put(k, ev);
                }
            }
        }

        List<EvaluacionDocenteDto.DetalleImportacion> detalles = new ArrayList<>();
        List<EvaluacionDocente> aGuardar = new ArrayList<>(acumulados.size());
        int totalGuardados = 0;
        int totalPromediados = 0;
        int totalNoEvaluados = 0;

        for (Acumulador acc : acumulados.values()) {
            Optional<Docente> docenteOpt;
            if (cacheDocentes) {
                Docente d = docentesPorDoc.get(acc.numeroDocumento);
                if (d == null) {
                    d = docentesPorDoc.get(acc.numeroDocumento.replaceAll("[.\\s,-]", ""));
                }
                docenteOpt = Optional.ofNullable(d);
            } else {
                docenteOpt = buscarDocentePorDocumento(acc.numeroDocumento);
            }
            if (docenteOpt.isEmpty()) {
                errores.add("Docente con identificación '" + acc.numeroDocumento + "' (" + acc.nombreExcel + ") no encontrado en el sistema.");
                continue;
            }

            Optional<Asignatura> asignaturaOpt = cacheAsignaturas
                    ? Optional.ofNullable(asignaturasPorCodigo.get(acc.codeCourse.toUpperCase(Locale.ROOT)))
                    : asignaturaRepository.findById(acc.codeCourse);
            if (asignaturaOpt.isEmpty()) {
                errores.add("Asignatura con código '" + acc.codeCourse + "' (" + acc.asignaturaExcel + ") no encontrada en el catálogo.");
                continue;
            }

            Docente docente = docenteOpt.get();
            Asignatura asignatura = asignaturaOpt.get();

            BigDecimal calificacionFinal;
            String etiqueta;
            if (acc.calificacionesPositivas.isEmpty()) {
                calificacionFinal = BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP);
                etiqueta = ETIQUETA_NO_EVALUADO;
                totalNoEvaluados++;
            } else {
                BigDecimal suma = BigDecimal.ZERO;
                for (BigDecimal nota : acc.calificacionesPositivas) {
                    suma = suma.add(nota);
                }
                calificacionFinal = suma.divide(
                        BigDecimal.valueOf(acc.calificacionesPositivas.size()), 2, RoundingMode.HALF_UP);
                etiqueta = calificacionFinal.toPlainString();
                if (acc.totalGrupos > 1) {
                    totalPromediados++;
                }
            }

            String claveEval = docente.getId() + "|" + asignatura.getCodeCourse().toUpperCase(Locale.ROOT);
            EvaluacionDocente evaluacion;
            if (cacheEvaluaciones && !evaluacionesPorClave.isEmpty()) {
                evaluacion = evaluacionesPorClave.get(claveEval);
            } else if (!cacheDocentes) {
                evaluacion = evaluacionDocenteRepository
                        .findByDocenteIdAndAsignaturaCodeCourseAndPeriodoId(
                                docente.getId(), asignatura.getCodeCourse(), periodoDestino.getId())
                        .orElse(null);
            } else {
                evaluacion = null;
            }
            if (evaluacion == null) {
                evaluacion = EvaluacionDocente.builder()
                        .docente(docente)
                        .asignatura(asignatura)
                        .periodo(periodoDestino)
                        .build();
                evaluacionesPorClave.put(claveEval, evaluacion);
            }
            evaluacion.setCalificacion(calificacionFinal);
            aGuardar.add(evaluacion);
            totalGuardados++;

            String nombreDocente = (docente.getNombres() + " " + docente.getApellidos()).trim();
            detalles.add(new EvaluacionDocenteDto.DetalleImportacion(
                    docente.getNumeroDocumento(),
                    nombreDocente,
                    asignatura.getCodeCourse(),
                    asignatura.getNameCourse(),
                    acc.totalGrupos,
                    calificacionFinal,
                    etiqueta));
        }

        if (!aGuardar.isEmpty()) {
            evaluacionDocenteRepository.saveAll(aGuardar);
        }

        return new EvaluacionDocenteDto.ImportacionExcelResponse(
                periodoDestino.getId(),
                periodoDestino.getNombre(),
                totalFilasLeidas,
                totalGuardados,
                totalPromediados,
                totalNoEvaluados,
                errores,
                detalles);
    }

    private Optional<Docente> buscarDocentePorDocumento(String numeroDocumento) {
        Optional<Docente> exacto = docenteRepository.findByNumeroDocumento(numeroDocumento);
        if (exacto.isPresent()) {
            return exacto;
        }
        String soloDigitos = numeroDocumento.replaceAll("[.\\s,-]", "");
        if (!soloDigitos.equals(numeroDocumento) && !soloDigitos.isBlank()) {
            return docenteRepository.findByNumeroDocumento(soloDigitos);
        }
        return Optional.empty();
    }

    private static boolean esFilaVacia(Row row, DataFormatter formatter) {
        for (int c = 0; c <= 5; c++) {
            Cell cell = row.getCell(c);
            if (cell != null && !formatter.formatCellValue(cell).trim().isEmpty()) {
                return false;
            }
        }
        return true;
    }

    private static boolean esFilaCabecera(String col0, String col2, String col5) {
        String c0 = col0.toLowerCase(Locale.ROOT);
        String c2 = col2.toLowerCase(Locale.ROOT);
        String c5 = col5.toLowerCase(Locale.ROOT);
        return c0.contains("identificaci") || c0.contains("cedula") || c0.contains("cédula")
                || c0.contains("documento") || c0.contains("numero") || c0.contains("número")
                || c2.contains("codigo") || c2.contains("código")
                || c5.contains("calificaci") || c5.contains("nota");
    }

    private static String leerTextoIdentificador(Cell cell, DataFormatter formatter) {
        if (cell == null) {
            return "";
        }
        if (cell.getCellType() == CellType.NUMERIC) {
            return BigDecimal.valueOf(cell.getNumericCellValue())
                    .stripTrailingZeros()
                    .toPlainString()
                    .trim();
        }
        return formatter.formatCellValue(cell).trim();
    }

    private static String leerTextoCodigo(Cell cell, DataFormatter formatter) {
        if (cell == null) {
            return "";
        }
        String valor;
        if (cell.getCellType() == CellType.NUMERIC) {
            valor = BigDecimal.valueOf(cell.getNumericCellValue())
                    .stripTrailingZeros()
                    .toPlainString();
        } else {
            valor = formatter.formatCellValue(cell);
        }
        return valor.trim().toUpperCase(Locale.ROOT);
    }

    /**
     * Lee la calificación de una celda.
     * Devuelve {@link Optional#empty()} si está vacía, es 0, o indica "No evaluado".
     */
    private static Optional<BigDecimal> leerCalificacion(Cell cell, DataFormatter formatter) {
        if (cell == null || cell.getCellType() == CellType.BLANK) {
            return Optional.empty();
        }
        BigDecimal valor;
        if (cell.getCellType() == CellType.NUMERIC) {
            valor = BigDecimal.valueOf(cell.getNumericCellValue());
        } else if (cell.getCellType() == CellType.FORMULA && cell.getCachedFormulaResultType() == CellType.NUMERIC) {
            valor = BigDecimal.valueOf(cell.getNumericCellValue());
        } else {
            String texto = formatter.formatCellValue(cell).trim();
            if (texto.isEmpty()
                    || texto.equalsIgnoreCase("no evaluado")
                    || texto.equalsIgnoreCase("sin evaluar")
                    || texto.equalsIgnoreCase("n/a")
                    || texto.equals("-")) {
                return Optional.empty();
            }
            String normalizado = texto.replace(',', '.');
            try {
                valor = new BigDecimal(normalizado);
            } catch (NumberFormatException ex) {
                throw new IllegalArgumentException("calificación inválida ('" + texto + "').");
            }
        }

        if (valor.compareTo(BigDecimal.ZERO) < 0 || valor.compareTo(CINCO) > 0) {
            throw new IllegalArgumentException("la calificación (" + valor.toPlainString() + ") debe estar entre 0 y 5.");
        }
        if (valor.compareTo(BigDecimal.ZERO) == 0) {
            return Optional.empty();
        }
        return Optional.of(valor);
    }

    private record ClaveGrupo(String numeroDocumento, String codeCourse) {
    }

    private static class Acumulador {
        final String numeroDocumento;
        final String nombreExcel;
        final String codeCourse;
        final String asignaturaExcel;
        final List<BigDecimal> calificacionesPositivas = new ArrayList<>();
        int totalGrupos = 0;

        Acumulador(String numeroDocumento, String nombreExcel, String codeCourse, String asignaturaExcel) {
            this.numeroDocumento = numeroDocumento;
            this.nombreExcel = nombreExcel;
            this.codeCourse = codeCourse;
            this.asignaturaExcel = asignaturaExcel;
        }
    }
}
