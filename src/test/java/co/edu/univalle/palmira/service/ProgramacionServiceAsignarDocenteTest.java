package co.edu.univalle.palmira.service;

import co.edu.univalle.palmira.dto.ProgramacionDto;
import co.edu.univalle.palmira.exception.BadRequestException;
import co.edu.univalle.palmira.exception.ConflictException;
import co.edu.univalle.palmira.exception.ResourceNotFoundException;
import co.edu.univalle.palmira.model.entity.Asignatura;
import co.edu.univalle.palmira.model.entity.CursoProgramacion;
import co.edu.univalle.palmira.model.entity.Docente;
import co.edu.univalle.palmira.model.entity.DisponibilidadDocente;
import co.edu.univalle.palmira.model.entity.PeriodoAcademico;
import co.edu.univalle.palmira.model.entity.Programa;
import co.edu.univalle.palmira.repository.*;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.security.access.AccessDeniedException;

import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class ProgramacionServiceAsignarDocenteTest {

    @Mock CursoProgramacionRepository cursoRepository;
    @Mock CohortePeriodoRepository cohorteRepository;
    @Mock PeriodoAcademicoRepository periodoRepository;
    @Mock ProgramaRepository programaRepository;
    @Mock PensumAcademicoRepository pensumRepository;
    @Mock DocenteAsignaturaService docenteAsignaturaService;
    @Mock BitacoraService bitacoraService;
    @Mock DocenteRepository docenteRepository;
    @Mock DisponibilidadDocenteRepository disponibilidadDocenteRepository;
    @Mock AsignaturaRepository asignaturaRepository;
    @Mock AccesoProgramaService accesoProgramaService;
    @Mock CargaDocenteService cargaDocenteService;
    @Mock ProgramacionExcelService programacionExcelService;

    @InjectMocks ProgramacionService service;

    PeriodoAcademico periodo;
    Programa programa;
    Docente ana;

    @BeforeEach
    void setUp() {
        periodo = PeriodoAcademico.builder().id(5L).build();
        programa = mock(Programa.class);
        when(programa.getCodeProgram()).thenReturn("P1");
        when(programa.getNameProgram()).thenReturn("Programa 1");
        ana = Docente.builder().id(12L).nombres("Ana").apellidos("Pérez").build();
        when(cursoRepository.save(any(CursoProgramacion.class))).thenAnswer(i -> i.getArgument(0));
        when(periodoRepository.existsById(5L)).thenReturn(true);
        when(programaRepository.existsById("P1")).thenReturn(true);
        when(asignaturaRepository.existsById("MAT101")).thenReturn(true);
        when(accesoProgramaService.alcanceActual())
                .thenReturn(new AccesoProgramaService.Alcance(true, null));
    }

    private CursoProgramacion curso(Integer horas, String estado, Docente docente) {
        return CursoProgramacion.builder()
                .id(101L)
                .periodo(periodo)
                .programa(programa)
                .asignatura(Asignatura.builder().codeCourse("MAT101").nameCourse("Cálculo")
                        .horasSemanales(horas != null ? java.math.BigDecimal.valueOf(horas) : null).build())
                .nombreAsignatura("Cálculo")
                .grupo(50)
                .estado(estado)
                .docente(docente)
                .build();
    }

    private void cursoCargado(CursoProgramacion c) {
        when(cursoRepository.findByIdWithDetails(101L)).thenReturn(Optional.of(c));
    }

    private void docenteBloqueado(Docente d) {
        when(docenteRepository.findByIdForUpdate(d.getId())).thenReturn(Optional.of(d));
        when(disponibilidadDocenteRepository.findAllByDocenteIdAndPeriodoIdOrderByDiaAscHoraInicioAsc(d.getId(), 5L))
                .thenReturn(List.of(franja(1, "08:00", "16:00")));
    }

    private DisponibilidadDocente franja(int dia, String inicio, String fin) {
        return DisponibilidadDocente.builder().dia(dia)
                .horaInicio(java.time.LocalTime.parse(inicio))
                .horaFin(java.time.LocalTime.parse(fin)).build();
    }

    // ------------------------------------------------------------ alcance del coordinador

    @Test
    void asignar_coordinadorEnOtroPrograma_lanzaAccessDenied_yNoGuarda() {
        cursoCargado(curso(4, CursoProgramacion.ESTADO_PROGRAMADO, null));
        doThrow(new AccessDeniedException("x")).when(accesoProgramaService).exigirProgramaPropio("P1");

        assertThrows(AccessDeniedException.class, () -> service.asignarDocente(101L, 12L, false));

        verify(cursoRepository, never()).save(any());
        verifyNoInteractions(cargaDocenteService);
    }

    @Test
    void porMateria_coordinadorEnOtroPrograma_lanzaAccessDenied_yNoTocaNada() {
        doThrow(new AccessDeniedException("x")).when(accesoProgramaService).exigirProgramaPropio("P1");

        assertThrows(AccessDeniedException.class,
                () -> service.asignarDocentePorMateria(5L, "P1", "MAT101", 1, 12L, false));

        verify(cursoRepository, never()).findByPeriodoAndAsignatura(anyLong(), anyString());
        verify(cursoRepository, never()).save(any());
    }

    // ------------------------------------------------------------ solo cursos generados

    @Test
    void porMateria_sinCursoGenerado_lanza404_yNoCreaCurso() {
        when(cursoRepository.findByPeriodoAndAsignatura(5L, "MAT101")).thenReturn(List.of());

        ResourceNotFoundException ex = assertThrows(ResourceNotFoundException.class,
                () -> service.asignarDocentePorMateria(5L, "P1", "MAT101", 1, 12L, false));

        assertEquals("La asignatura no está programada en este período para el programa", ex.getMessage());
        verify(cursoRepository, never()).save(any());
    }

    @Test
    void porMateria_cursoExcluidoNoCuenta_lanza404() {
        CursoProgramacion excluido = curso(4, CursoProgramacion.ESTADO_EXCLUIDO, null);
        when(cursoRepository.findByPeriodoAndAsignatura(5L, "MAT101")).thenReturn(List.of(excluido));

        assertThrows(ResourceNotFoundException.class,
                () -> service.asignarDocentePorMateria(5L, "P1", "MAT101", 1, 12L, false));
        verify(cursoRepository, never()).save(any());
    }

    @Test
    void porMateria_cursoGenerado_asignaSinCrearOtro() {
        CursoProgramacion c = curso(4, CursoProgramacion.ESTADO_PROGRAMADO, null);
        when(cursoRepository.findByPeriodoAndAsignatura(5L, "MAT101")).thenReturn(List.of(c));
        cursoCargado(c);
        docenteBloqueado(ana);

        ProgramacionDto.CursoResponse r = service.asignarDocentePorMateria(5L, "P1", "MAT101", 1, 12L, false);

        assertEquals(12L, r.getIdDocente());
        verify(cursoRepository, times(1)).save(any(CursoProgramacion.class));
    }

    // ------------------------------------------------------------ disponibilidad y plazo

    @Test
    void asignar_docenteSinDisponibilidadEnPeriodo_rechazaYNoGuarda() {
        cursoCargado(curso(4, CursoProgramacion.ESTADO_PROGRAMADO, null));
        docenteBloqueado(ana);
        when(disponibilidadDocenteRepository.findAllByDocenteIdAndPeriodoIdOrderByDiaAscHoraInicioAsc(12L, 5L))
                .thenReturn(List.of());

        BadRequestException ex = assertThrows(BadRequestException.class,
                () -> service.asignarDocente(101L, 12L, false));

        assertEquals("El docente seleccionado no tiene disponibilidad horaria registrada para este período",
                ex.getMessage());
        verify(cursoRepository, never()).save(any());
        verify(cargaDocenteService, never()).validar(anyLong(), anyLong(), anyLong(), anyInt());
    }

    @Test
    void asignar_disponibilidadMenorQueHorasMateria_rechaza() {
        cursoCargado(curso(3, CursoProgramacion.ESTADO_PROGRAMADO, null));
        docenteBloqueado(ana);
        when(disponibilidadDocenteRepository.findAllByDocenteIdAndPeriodoIdOrderByDiaAscHoraInicioAsc(12L, 5L))
                .thenReturn(List.of(franja(5, "13:00", "15:00")));
        assertThrows(ConflictException.class, () -> service.asignarDocente(101L, 12L, false));
        verify(cursoRepository, never()).save(any());
    }

    @Test
    void asignar_descuentaHorasYaAsignadasDeDisponibilidad() {
        cursoCargado(curso(4, CursoProgramacion.ESTADO_PROGRAMADO, null));
        docenteBloqueado(ana);
        when(cursoRepository.sumarHorasExcluyendo(12L, 5L, 101L)).thenReturn(java.math.BigDecimal.valueOf(5));
        // 8 horas registradas - 5 ya comprometidas = 3; no alcanza para 4.
        assertThrows(ConflictException.class, () -> service.asignarDocente(101L, 12L, false));
        verify(cursoRepository, never()).save(any());
    }

    @Test
    void asignar_conHorasSuficientesYAsignacionesPrevias_permite() {
        cursoCargado(curso(3, CursoProgramacion.ESTADO_PROGRAMADO, null));
        docenteBloqueado(ana);
        when(cursoRepository.sumarHorasExcluyendo(12L, 5L, 101L)).thenReturn(java.math.BigDecimal.valueOf(5));
        assertDoesNotThrow(() -> service.asignarDocente(101L, 12L, false));
        verify(cursoRepository).save(any());
    }

    @Test
    void asignar_coordinadorFueraDelPlazo_rechazaYNoGuarda() {
        PeriodoAcademico cerrado = PeriodoAcademico.builder()
                .id(5L)
                .plazoCoordinadorInicio(java.time.Instant.now().minusSeconds(7200))
                .plazoCoordinadorFin(java.time.Instant.now().minusSeconds(3600))
                .build();
        cursoCargado(CursoProgramacion.builder()
                .id(101L).periodo(cerrado).programa(programa)
                .asignatura(Asignatura.builder().codeCourse("MAT101").horasSemanales(java.math.BigDecimal.valueOf(4)).build())
                .estado(CursoProgramacion.ESTADO_PROGRAMADO).build());
        when(accesoProgramaService.alcanceActual())
                .thenReturn(new AccesoProgramaService.Alcance(false, "P1"));

        ConflictException ex = assertThrows(ConflictException.class,
                () -> service.asignarDocente(101L, 12L, false));

        assertEquals(ProgramacionService.MSG_PLAZO_CERRADO, ex.getMessage());
        verify(cursoRepository, never()).save(any());
        verifyNoInteractions(docenteRepository, disponibilidadDocenteRepository, cargaDocenteService);
    }

    // ------------------------------------------------------------ límite de horas

    @Test
    void asignar_asignaturaSinHoras_lanzaBadRequestConMensajeExacto() {
        cursoCargado(curso(null, CursoProgramacion.ESTADO_PROGRAMADO, null));
        docenteBloqueado(ana);

        BadRequestException ex = assertThrows(BadRequestException.class,
                () -> service.asignarDocente(101L, 12L, false));

        assertEquals("La asignatura no tiene horas semanales definidas; defínalas antes de asignar docente",
                ex.getMessage());
        verify(cursoRepository, never()).save(any());
    }

    @Test
    void asignar_excedeLimite_lanzaConflict_yNoGuarda() {
        CursoProgramacion c = curso(4, CursoProgramacion.ESTADO_PROGRAMADO, null);
        cursoCargado(c);
        docenteBloqueado(ana);
        doThrow(new ConflictException("El docente ya tiene 18 h en este período; este curso suma 4 h (límite 20 h)"))
                .when(cargaDocenteService).validar(12L, 5L, 101L, java.math.BigDecimal.valueOf(4));

        ConflictException ex = assertThrows(ConflictException.class,
                () -> service.asignarDocente(101L, 12L, false));

        assertEquals("El docente ya tiene 18 h en este período; este curso suma 4 h (límite 20 h)", ex.getMessage());
        verify(cursoRepository, never()).save(any());
        assertNull(c.getDocente());
    }

    @Test
    void asignar_dentroDelLimite_guardaYMarcaAsignado() {
        cursoCargado(curso(4, CursoProgramacion.ESTADO_PROGRAMADO, null));
        docenteBloqueado(ana);

        ProgramacionDto.CursoResponse r = service.asignarDocente(101L, 12L, false);

        assertEquals(12L, r.getIdDocente());
        assertEquals(CursoProgramacion.ESTADO_ASIGNADO, r.getEstado());
        verify(cargaDocenteService).validar(12L, 5L, 101L, java.math.BigDecimal.valueOf(4));
    }

    @Test
    void asignar_mismoDocenteMismoCurso_validaExcluyendoElPropioCurso() {
        cursoCargado(curso(4, CursoProgramacion.ESTADO_ASIGNADO, ana));
        docenteBloqueado(ana);

        assertDoesNotThrow(() -> service.asignarDocente(101L, 12L, false));

        verify(cargaDocenteService).validar(12L, 5L, 101L, java.math.BigDecimal.valueOf(4));
    }

    // ------------------------------------------------------------ lo que no debe cambiar

    @Test
    void desasignar_idDocenteNull_noValidaNiExigeHoras() {
        CursoProgramacion c = curso(null, CursoProgramacion.ESTADO_ASIGNADO, ana);
        cursoCargado(c);

        ProgramacionDto.CursoResponse r = service.asignarDocente(101L, null, false);

        assertNull(r.getIdDocente());
        assertEquals(CursoProgramacion.ESTADO_PROGRAMADO, r.getEstado());
        verifyNoInteractions(cargaDocenteService);
        verify(docenteRepository, never()).findByIdForUpdate(anyLong());
    }

    @Test
    void asignar_cursoExcluido_sigueRechazando() {
        cursoCargado(curso(4, CursoProgramacion.ESTADO_EXCLUIDO, null));

        assertThrows(BadRequestException.class, () -> service.asignarDocente(101L, 12L, false));
        verifyNoInteractions(cargaDocenteService);
    }

    @Test
    void asignar_docenteInactivo_sigueRechazando() {
        Docente inactivo = Docente.builder().id(12L).nombres("Ana").apellidos("Pérez").estado(false).build();
        cursoCargado(curso(4, CursoProgramacion.ESTADO_PROGRAMADO, null));
        docenteBloqueado(inactivo);

        assertThrows(BadRequestException.class, () -> service.asignarDocente(101L, 12L, false));
        verifyNoInteractions(cargaDocenteService);
    }

    @Test
    void asignar_reemplazoSinConfirmar_sigueRechazandoConConflict() {
        Docente otro = Docente.builder().id(9L).nombres("Luis").apellidos("Gómez").build();
        cursoCargado(curso(4, CursoProgramacion.ESTADO_ASIGNADO, otro));

        assertThrows(ConflictException.class, () -> service.asignarDocente(101L, 12L, false));
        verifyNoInteractions(cargaDocenteService);
    }

    @Test
    void asignar_cursoInexistente_lanza404() {
        when(cursoRepository.findByIdWithDetails(999L)).thenReturn(Optional.empty());

        assertThrows(ResourceNotFoundException.class, () -> service.asignarDocente(999L, 12L, false));
    }

    @Test
    void asignar_dosDias_horarioDivididoExitoso() {
        cursoCargado(curso(4, CursoProgramacion.ESTADO_PROGRAMADO, null));
        docenteBloqueado(ana);
        when(disponibilidadDocenteRepository.findAllByDocenteIdAndPeriodoIdOrderByDiaAscHoraInicioAsc(12L, 5L))
                .thenReturn(List.of(
                        franja(1, "08:00", "12:00"),
                        franja(3, "08:00", "12:00")
                ));
        when(cursoRepository.findByPeriodoIdWithDetails(5L)).thenReturn(List.of());

        java.time.LocalTime h8 = java.time.LocalTime.of(8, 0);
        java.time.LocalTime h10 = java.time.LocalTime.of(10, 0);

        ProgramacionDto.CursoResponse r = service.asignarDocente(101L, 12L, false,
                1, h8, h10, 3, h8, h10, "Lunes 08:00 - 10:00 / Miércoles 08:00 - 10:00");

        assertEquals(12L, r.getIdDocente());
        assertEquals(1, r.getDia());
        assertEquals(h8, r.getHoraInicio());
        assertEquals(h10, r.getHoraFin());
        assertEquals(3, r.getDia2());
        assertEquals(h8, r.getHoraInicio2());
        assertEquals(h10, r.getHoraFin2());
        assertEquals("Lunes 08:00 - 10:00 / Miércoles 08:00 - 10:00", r.getHorario());
    }

    @Test
    void asignar_dosDias_mismoDiaRechaza() {
        cursoCargado(curso(4, CursoProgramacion.ESTADO_PROGRAMADO, null));
        docenteBloqueado(ana);
        when(disponibilidadDocenteRepository.findAllByDocenteIdAndPeriodoIdOrderByDiaAscHoraInicioAsc(12L, 5L))
                .thenReturn(List.of(franja(1, "08:00", "16:00")));

        java.time.LocalTime h8 = java.time.LocalTime.of(8, 0);
        java.time.LocalTime h10 = java.time.LocalTime.of(10, 0);
        java.time.LocalTime h14 = java.time.LocalTime.of(14, 0);
        java.time.LocalTime h16 = java.time.LocalTime.of(16, 0);

        BadRequestException ex = assertThrows(BadRequestException.class, () ->
                service.asignarDocente(101L, 12L, false,
                        1, h8, h10, 1, h14, h16, "Horario"));
        assertEquals("Los dos días de clase deben ser diferentes", ex.getMessage());
    }
}