package co.edu.univalle.palmira.service;

import co.edu.univalle.palmira.exception.ResourceNotFoundException;
import co.edu.univalle.palmira.model.entity.Escuela;
import co.edu.univalle.palmira.repository.EscuelaRepository;
import co.edu.univalle.palmira.repository.ProgramaRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

@Service
@RequiredArgsConstructor
public class ProgramaEscuelaService {

    private final ProgramaRepository programaRepository;
    private final EscuelaRepository escuelaRepository;

    @Transactional(readOnly = true)
    public List<String> listarCodigosPorPrograma(String codeProgram) {
        return escuelaRepository.findByPrograma(codeProgram).stream()
                .map(Escuela::getCodigo)
                .toList();
    }

    @Transactional
    public List<String> actualizarEscuelasDePrograma(String codeProgram, List<String> codigos) {
        if (!programaRepository.existsById(codeProgram)) {
            throw new ResourceNotFoundException("Programa no encontrado: " + codeProgram);
        }
        Set<String> limpios = new LinkedHashSet<>();
        if (codigos != null) {
            for (String c : codigos) {
                if (c != null && !c.isBlank()) {
                    limpios.add(c.trim().toUpperCase());
                }
            }
        }
        escuelaRepository.deleteByPrograma(codeProgram);
        List<String> guardados = new ArrayList<>();
        if (!limpios.isEmpty()) {
            Set<String> existentes = new LinkedHashSet<>();
            for (Escuela e : escuelaRepository.findAllById(limpios)) {
                existentes.add(e.getCodigo().toUpperCase());
            }
            boolean primera = true;
            for (String cod : limpios) {
                if (!existentes.contains(cod)) continue;
                escuelaRepository.insertProgramaEscuela(codeProgram, cod, primera);
                guardados.add(cod);
                primera = false;
            }
        }
        return guardados;
    }
}
