package co.edu.univalle.palmira.repository;

import co.edu.univalle.palmira.model.entity.Escuela;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;

public interface EscuelaRepository extends JpaRepository<Escuela, String> {

    List<Escuela> findAllByOrderByCodigoAsc();

    /**
     * Unidades académicas cuyas electivas profesionales puede programar el programa
     * (la propia primero).
     */
    @Query(value = "SELECT ua.* FROM unidades_academicas ua JOIN programa_unidades_academicas pua ON pua.codigo_unidad_academica = ua.codigo "
            + "WHERE pua.code_program = :codeProgram ORDER BY pua.propia DESC, ua.codigo", nativeQuery = true)
    List<Escuela> findByPrograma(@Param("codeProgram") String codeProgram);

    @Modifying
    @Query(value = "DELETE FROM public.programa_unidades_academicas WHERE code_program = :codeProgram", nativeQuery = true)
    void deleteByPrograma(@Param("codeProgram") String codeProgram);

    @Modifying
    @Query(value = "INSERT INTO public.programa_unidades_academicas (code_program, codigo_unidad_academica, propia) "
            + "VALUES (:codeProgram, :codigoUnidad, :propia) ON CONFLICT (code_program, codigo_unidad_academica) DO NOTHING", nativeQuery = true)
    void insertProgramaEscuela(@Param("codeProgram") String codeProgram,
                               @Param("codigoUnidad") String codigoUnidad,
                               @Param("propia") boolean propia);
}
