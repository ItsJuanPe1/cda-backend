package co.edu.univalle.palmira.repository;

import co.edu.univalle.palmira.model.entity.PensumAcademico;
import co.edu.univalle.palmira.model.entity.PensumId;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.Lock;
import java.util.Collection;
import java.util.List;

@Repository
public interface PensumAcademicoRepository extends JpaRepository<PensumAcademico, PensumId> {

    @Query("SELECT p FROM PensumAcademico p " +
            "JOIN FETCH p.asignatura a " +
            "LEFT JOIN FETCH a.escuela e " +
            "LEFT JOIN FETCH e.facultad " +
            "JOIN FETCH p.programa " +
            "WHERE p.id.codeProgram = :codeProgram AND p.vigente = true " +
            "ORDER BY p.semestre ASC, a.nameCourse ASC")
    List<PensumAcademico> findByCodeProgramWithDetails(@Param("codeProgram") String codeProgram);

    // Pensum completo en UNA sola consulta (evita el N+1 de findAll() con
    // relaciones LAZY)
    @Query("SELECT p FROM PensumAcademico p " +
            "JOIN FETCH p.asignatura a " +
            "LEFT JOIN FETCH a.escuela e " +
            "LEFT JOIN FETCH e.facultad " +
            "JOIN FETCH p.programa " +
            "WHERE p.vigente = true " +
            "ORDER BY p.id.codeProgram ASC, p.semestre ASC, a.nameCourse ASC")
    List<PensumAcademico> findAllWithAsignatura();

    // Conteo de materias por programa en UNA sola consulta: filas [code_program,
    // total]
    @Query("SELECT p.id.codeProgram, COUNT(p) FROM PensumAcademico p WHERE p.vigente = true GROUP BY p.id.codeProgram")
    List<Object[]> contarAsignaturasPorPrograma();

    List<PensumAcademico> findByIdCodeCourse(String codeCourse);

    boolean existsByIdCodeProgramInAndIdCodeCourse(Collection<String> codePrograms, String codeCourse);

    @Query("SELECT COUNT(p) FROM PensumAcademico p WHERE p.id.codeProgram = :codeProgram AND p.vigente = true")
    long countByIdCodeProgram(@Param("codeProgram") String codeProgram);

    List<PensumAcademico> findByIdCodeProgramAndVigenteTrue(String codeProgram);

    List<PensumAcademico> findByIdCodeProgramAndVigenteFalseOrderByFechaDesactivacionDesc(String codeProgram);

    @Query("SELECT p FROM PensumAcademico p JOIN FETCH p.asignatura a LEFT JOIN FETCH a.escuela e LEFT JOIN FETCH e.facultad JOIN FETCH p.programa WHERE p.id.codeProgram = :codeProgram AND p.id.version = :version ORDER BY p.semestre ASC, a.nameCourse ASC")
    List<PensumAcademico> findByIdCodeProgramAndIdVersion(@Param("codeProgram") String codeProgram,
                                                          @Param("version") Integer version);

    @Query("SELECT COALESCE(MAX(p.id.version), 0) FROM PensumAcademico p WHERE p.id.codeProgram = :codeProgram")
    Integer findMaxVersion(@Param("codeProgram") String codeProgram);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT p FROM PensumAcademico p WHERE p.id.codeProgram = :codeProgram")
    List<PensumAcademico> lockByProgram(@Param("codeProgram") String codeProgram);

    @Query("SELECT DISTINCT p.numeroResolucion FROM PensumAcademico p WHERE p.id.codeProgram = :codeProgram AND p.numeroResolucion IS NOT NULL")
    List<String> findDistinctNumeroResolucionByCodeProgram(@Param("codeProgram") String codeProgram);

    @Query("SELECT p FROM PensumAcademico p JOIN FETCH p.asignatura WHERE p.id.codeProgram = :codeProgram AND p.numeroResolucion = :numeroResolucion AND p.semestre = :semestre AND p.activo = true")
    List<PensumAcademico> findActiveByCodeProgramAndResolucionAndSemestre(
            @Param("codeProgram") String codeProgram,
            @Param("numeroResolucion") String numeroResolucion,
            @Param("semestre") Integer semestre);

    /**
     * Fallback para programas cuyas filas en pensum_academico tienen numero_resolucion = NULL
     * (datos anteriores a la migración V20). Ignora el filtro de resolución.
     */
    @Query("SELECT p FROM PensumAcademico p JOIN FETCH p.asignatura WHERE p.id.codeProgram = :codeProgram AND p.semestre = :semestre AND p.activo = true")
    List<PensumAcademico> findActiveByCodeProgramAndSemestre(
            @Param("codeProgram") String codeProgram,
            @Param("semestre") Integer semestre);

    @Query("SELECT p FROM PensumAcademico p JOIN FETCH p.asignatura a LEFT JOIN FETCH a.escuela e LEFT JOIN FETCH e.facultad WHERE p.id.codeProgram IN :codePrograms AND p.activo = true")
    List<PensumAcademico> findActiveByCodeProgramIn(@Param("codePrograms") Collection<String> codePrograms);

    /**
     * Obtiene la resolución más reciente (vigente) del pensum de un programa.
     * Se usa para auto-poblar la resolución cuando el programa no la tiene en su tabla.
     */
    @Query("SELECT p.numeroResolucion FROM PensumAcademico p WHERE p.id.codeProgram = :codeProgram AND p.vigente = true AND p.numeroResolucion IS NOT NULL ORDER BY p.id.version DESC")
    List<String> findResolucionVigenteByCodeProgram(@Param("codeProgram") String codeProgram);

    @Query("SELECT DISTINCT p.id.codeProgram, p.numeroResolucion FROM PensumAcademico p WHERE p.vigente = true AND p.numeroResolucion IS NOT NULL")
    List<Object[]> findResolucionesVigentesPorPrograma();

    @Query("SELECT DISTINCT p.id.codeProgram, p.semestre, p.numeroResolucion FROM PensumAcademico p WHERE p.id.codeProgram IN :codePrograms AND p.activo = true")
    List<Object[]> findActiveSemestreResolucionByCodePrograms(@Param("codePrograms") Collection<String> codePrograms);
}
