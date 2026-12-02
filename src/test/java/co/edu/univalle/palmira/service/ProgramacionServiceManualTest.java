package co.edu.univalle.palmira.service;

import co.edu.univalle.palmira.config.CuposProperties;
import co.edu.univalle.palmira.dto.ProgramacionDto;
import co.edu.univalle.palmira.exception.ConflictException;
import co.edu.univalle.palmira.model.entity.Asignatura;
import co.edu.univalle.palmira.model.entity.CursoProgramacion;
import co.edu.univalle.palmira.model.entity.PeriodoAcademico;
import co.edu.univalle.palmira.model.entity.Programa;
import co.edu.univalle.palmira.model.enums.AccionBitacora;
import co.edu.univalle.palmira.model.enums.Jornada;
import co.edu.univalle.palmira.repository.AsignaturaRepository;
import co.edu.univalle.palmira.repository.CohortePeriodoRepository;
import co.edu.univalle.palmira.repository.CursoProgramacionRepository;
import co.edu.univalle.palmira.repository.DisponibilidadDocenteRepository;
import co.edu.univalle.palmira.repository.DocenteRepository;
import co.edu.univalle.palmira.repository.PensumAcademicoRepository;
import co.edu.univalle.palmira.repository.PeriodoAcademicoRepository;
import co.edu.univalle.palmira.repository.ProgramaRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class ProgramacionServiceManualTest {

    @Mock private CursoProgramacionRepository cursoRepository;
    @Mock private CohortePeriodoRepository cohorteRepository;
    @Mock private PeriodoAcademicoRepository periodoRepository;
    @Mock private ProgramaRepository programaRepository;
    @Mock private PensumAcademicoRepository pensumRepository;
    @Mock private DocenteAsignaturaService docenteAsignaturaService;
    @Mock private BitacoraService bitacoraService;
    @Mock private DocenteRepository docenteRepository;
    @Mock private DisponibilidadDocenteRepository disponibilidadDocenteRepository;
    @Mock private AsignaturaRepository asignaturaRepository;
    @Mock private AccesoProgramaService accesoProgramaService;
    @Mock private CargaDocenteService cargaDocenteService;
    @Mock private ProgramacionExcelService programacionExcelService;

    private ProgramacionService service;
    private PeriodoAcademico periodo;
    private Programa programa;
    private Asignatura asignatura;

    @BeforeEach
    void setUp() {
        CuposProperties cuposProperties = new CuposProperties();
        cuposProperties.setMaxPorGrupo(60);
        service = new ProgramacionService(
                cursoRepository, cohorteRepository, periodoRepository, programaRepository,
                pensumRepository, docenteAsignaturaService, bitacoraService, docenteRepository,
                disponibilidadDocenteRepository, asignaturaRepository, accesoProgramaService,
                cargaDocenteService, cuposProperties, programacionExcelService);

        periodo = PeriodoAcademico.builder().id(10L).nombre("2027-1").estado("VIGENTE").vigente(true).build();
        programa = Programa.builder().codeProgram("3461-DIU").nameProgram("Psicología")
                .numeroSemestre(10).jornada(Jornada.DIURNA).numeroResolucion("RES-242-2020").build();
        asignatura = Asignatura.builder().codeCourse("402222M").nameCourse("PRÁCTICA PROFESIONAL SUPERVISADA I")
                .credits(7).horasSemanales(BigDecimal.valueOf(16)).activo(true).build();

        lenient().when(cursoRepository.save(any(CursoProgramacion.class))).thenAnswer(inv -> {
            CursoProgramacion c = inv.getArgument(0);
            if (c.getId() == null) c.setId(500L);
            return c;
        });
    }

    @Test
    void crearCursoManual_sinGruposPrevios_asignaGrupo50YRegistraBitacora() {
        when(periodoRepository.findById(10L)).thenReturn(Optional.of(periodo));
        when(programaRepository.findById("3461-DIU")).thenReturn(Optional.of(programa));
        when(asignaturaRepository.findById("402222M")).thenReturn(Optional.of(asignatura));
        when(cohorteRepository.findByPeriodoIdAndCodeProgram(10L, "3461-DIU")).thenReturn(List.of());
        when(cursoRepository.findByPeriodoAndAsignaturaForUpdate(10L, "402222M")).thenReturn(List.of());

        ProgramacionDto.CursoResponse resp = service.crearCursoManual(
                new ProgramacionDto.CrearCursoManualRequest(10L, "3461-DIU", "402222M", 9, "DIURNA", 25, "Grupo inicial"));

        assertEquals(50, resp.getGrupo());
        assertEquals("402222M-50", resp.getCodigoCurso());
        assertEquals(9, resp.getSemestre());
        assertEquals(25, resp.getCupos());
        verify(bitacoraService).registrar(eq(AccionBitacora.CREAR), eq("CURSO"), eq("500"), eq(10L), isNull(), anyMap());
    }

    @Test
    void crearCursoManual_conGrupo50Existente_creaGrupo51Consecutivo() {
        when(periodoRepository.findById(10L)).thenReturn(Optional.of(periodo));
        when(programaRepository.findById("3461-DIU")).thenReturn(Optional.of(programa));
        when(asignaturaRepository.findById("402222M")).thenReturn(Optional.of(asignatura));
        when(cohorteRepository.findByPeriodoIdAndCodeProgram(10L, "3461-DIU")).thenReturn(List.of());

        CursoProgramacion existente = CursoProgramacion.builder()
                .id(499L).periodo(periodo).programa(programa).asignatura(asignatura)
                .grupo(50).estado(CursoProgramacion.ESTADO_PROGRAMADO).build();
        when(cursoRepository.findByPeriodoAndAsignaturaForUpdate(10L, "402222M")).thenReturn(List.of(existente));

        ProgramacionDto.CursoResponse resp = service.crearCursoManual(
                new ProgramacionDto.CrearCursoManualRequest(10L, "3461-DIU", "402222M", 9, "DIURNA", 20, "Segundo grupo"));

        assertEquals(51, resp.getGrupo());
        assertEquals("402222M-51", resp.getCodigoCurso());
    }

    @Test
    void crearCursoManual_periodoEnHistorial_lanza409() {
        periodo.setEstado("HISTORIAL");
        when(periodoRepository.findById(10L)).thenReturn(Optional.of(periodo));

        assertThrows(ConflictException.class, () -> service.crearCursoManual(
                new ProgramacionDto.CrearCursoManualRequest(10L, "3461-DIU", "402222M", 9, "DIURNA", 20, null)));
        verify(cursoRepository, never()).save(any());
    }

    @Test
    void eliminarCurso_sinDocente_eliminaYRegistraBitacora() {
        CursoProgramacion c = CursoProgramacion.builder()
                .id(501L).periodo(periodo).programa(programa).asignatura(asignatura)
                .semestre(9).jornada(Jornada.DIURNA).grupo(50)
                .estado(CursoProgramacion.ESTADO_PROGRAMADO).build();
        when(cursoRepository.findByIdWithDetails(501L)).thenReturn(Optional.of(c));
        when(cursoRepository.findByPeriodoAndAsignaturaForUpdate(10L, "402222M")).thenReturn(List.of());

        assertDoesNotThrow(() -> service.eliminarCurso(501L));

        verify(cursoRepository).delete(c);
        verify(bitacoraService).registrar(eq(AccionBitacora.ELIMINAR), eq("CURSO"), eq("501"), eq(10L), anyMap(), anyMap());
    }

    @Test
    void eliminarCurso_conDocente_lanza409() {
        co.edu.univalle.palmira.model.entity.Docente doc = co.edu.univalle.palmira.model.entity.Docente.builder().id(1L).build();
        CursoProgramacion c = CursoProgramacion.builder()
                .id(502L).periodo(periodo).programa(programa).asignatura(asignatura)
                .docente(doc).grupo(50).estado(CursoProgramacion.ESTADO_ASIGNADO).build();
        when(cursoRepository.findByIdWithDetails(502L)).thenReturn(Optional.of(c));

        assertThrows(ConflictException.class, () -> service.eliminarCurso(502L));
        verify(cursoRepository, never()).delete(any());
    }

    @Test
    void confirmarRevision_cursoActivo_marcaConfirmadaYRegistraBitacora() {
        CursoProgramacion c = CursoProgramacion.builder()
                .id(503L).periodo(periodo).programa(programa).asignatura(asignatura)
                .semestre(9).jornada(Jornada.DIURNA).grupo(50)
                .estado(CursoProgramacion.ESTADO_PROGRAMADO)
                .revisionConfirmada(false).build();
        when(cursoRepository.findById(503L)).thenReturn(Optional.of(c));

        ProgramacionDto.CursoResponse resp = service.confirmarRevision(503L);

        assertTrue(c.isRevisionConfirmada());
        assertFalse(resp.isRequiereRevision());
        assertNull(resp.getMotivoRevision());
        verify(cursoRepository).save(c);
        verify(bitacoraService).registrar(eq(AccionBitacora.EDITAR), eq("CURSO"), eq("503"), eq(10L), anyMap(), anyMap());
    }

    @Test
    void confirmarRevision_cursoExcluido_lanza400() {
        CursoProgramacion c = CursoProgramacion.builder()
                .id(504L).periodo(periodo).programa(programa).asignatura(asignatura)
                .estado(CursoProgramacion.ESTADO_EXCLUIDO).build();
        when(cursoRepository.findById(504L)).thenReturn(Optional.of(c));

        assertThrows(co.edu.univalle.palmira.exception.BadRequestException.class,
                () -> service.confirmarRevision(504L));
        verify(cursoRepository, never()).save(any());
    }
}
