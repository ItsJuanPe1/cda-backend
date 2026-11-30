package co.edu.univalle.palmira.controller;

import co.edu.univalle.palmira.dto.GoogleLoginRequest;
import co.edu.univalle.palmira.dto.LoginResponse;
import co.edu.univalle.palmira.exception.BadRequestException;
import co.edu.univalle.palmira.exception.ResourceNotFoundException;
import co.edu.univalle.palmira.model.entity.Usuario;
import co.edu.univalle.palmira.repository.UsuarioRepository;
import co.edu.univalle.palmira.service.GoogleAuthService;
import com.fasterxml.jackson.annotation.JsonProperty;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/auth")
@Tag(name = "Autenticación", description = "Endpoints para inicio de sesión con Google y gestión de credenciales")
public class AuthController {
    private final GoogleAuthService googleAuthService;
    private final UsuarioRepository usuarioRepository;

    @Autowired
    public AuthController(GoogleAuthService googleAuthService, UsuarioRepository usuarioRepository) {
        this.googleAuthService = googleAuthService;
        this.usuarioRepository = usuarioRepository;
    }

    public AuthController(GoogleAuthService googleAuthService) {
        this(googleAuthService, null);
    }

    @PostMapping("/google")
    @Operation(summary = "Iniciar sesión con Google ID Token")
    public LoginResponse loginWithGoogle(@Valid @RequestBody GoogleLoginRequest request) {
        return googleAuthService.login(request);
    }

    public record MiPerfilUsuarioResponse(
            @JsonProperty("id") Integer id,
            @JsonProperty("nombre") String nombre,
            @JsonProperty("apellido") String apellido,
            @JsonProperty("email") String email,
            @JsonProperty("email_personal") String emailPersonal,
            @JsonProperty("celular") String celular,
            @JsonProperty("rol") Integer rol
    ) {}

    public record ActualizarMiPerfilRequest(
            @JsonProperty("nombre")
            @NotBlank(message = "El nombre es obligatorio")
            @Size(max = 150, message = "El nombre no puede exceder 150 caracteres")
            String nombre,

            @JsonProperty("apellido")
            @NotBlank(message = "El apellido es obligatorio")
            @Size(max = 150, message = "El apellido no puede exceder 150 caracteres")
            String apellido,

            @JsonProperty("celular")
            @NotBlank(message = "El celular es obligatorio")
            @Pattern(regexp = "^3[0-9]{9}$", message = "El celular debe tener 10 dígitos y empezar por 3")
            String celular,

            @JsonProperty("email_personal")
            @Size(max = 150, message = "El correo personal no puede exceder 150 caracteres")
            @Pattern(regexp = "^\\s*$|^\\s*[A-Za-z0-9._%+\\-]+@[A-Za-z0-9\\-]+(\\.[A-Za-z0-9\\-]+)*\\.[A-Za-z]{2,}\\s*$", message = "El correo personal no tiene un formato válido")
            String emailPersonal
    ) {}

    @GetMapping("/mi-perfil")
    @PreAuthorize("isAuthenticated()")
    @Operation(summary = "Consultar el perfil de usuario autenticado")
    public MiPerfilUsuarioResponse obtenerMiPerfil(Authentication auth) {
        Usuario u = usuarioRepository.buscarPorCorreoInstitucional(auth.getName())
                .orElseThrow(() -> new ResourceNotFoundException("Usuario no encontrado"));
        return toResponse(u);
    }

    @PutMapping("/mi-perfil")
    @PreAuthorize("isAuthenticated()")
    @Operation(summary = "Actualizar el perfil del usuario autenticado (ej. Administrador)")
    public MiPerfilUsuarioResponse actualizarMiPerfil(
            Authentication auth,
            @Valid @RequestBody ActualizarMiPerfilRequest req) {
        Usuario u = usuarioRepository.buscarPorCorreoInstitucional(auth.getName())
                .orElseThrow(() -> new ResourceNotFoundException("Usuario no encontrado"));
        String nombre = req.nombre().trim();
        String apellido = req.apellido().trim();
        String celular = (req.celular() == null || req.celular().isBlank()) ? null : req.celular().trim();
        String emailPersonal = (req.emailPersonal() == null || req.emailPersonal().isBlank())
                ? null : req.emailPersonal().trim().toLowerCase();
        if (emailPersonal != null && emailPersonal.endsWith("@correounivalle.edu.co")) {
            throw new BadRequestException("El correo personal no puede ser institucional");
        }
        u.setNombre(nombre);
        u.setApellido(apellido);
        u.setCelular(celular);
        u.setEmailPersonal(emailPersonal);
        Usuario guardado = usuarioRepository.save(u);
        return toResponse(guardado);
    }

    private static MiPerfilUsuarioResponse toResponse(Usuario u) {
        return new MiPerfilUsuarioResponse(
                u.getId(),
                u.getNombre(),
                u.getApellido(),
                u.getEmailInstitucional(),
                u.getEmailPersonal(),
                u.getCelular(),
                u.getRol()
        );
    }
}

