package com.centroconectado.api.security;

import com.centroconectado.api.usuarios.UsuarioRepository;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Logout real con JWT stateless: el id del token (jti) queda en una lista de revocados hasta que vence.
 * El filtro JWT consulta esta lista en cada request.
 */
@Service
public class RevocacionTokenService {

    private final TokenRevocadoRepository repository;
    private final UsuarioRepository usuarioRepository;
    private final Clock clock;

    public RevocacionTokenService(TokenRevocadoRepository repository, UsuarioRepository usuarioRepository,
                                  Clock clock) {
        this.repository = repository;
        this.usuarioRepository = usuarioRepository;
        this.clock = clock;
    }

    /**
     * Un token deja de valer si se cerró con logout o si se emitió antes de un cambio de área o de rol de su
     * dueño ({@code tokens_validos_desde}): ese token lleva el área vieja y abriría documentos y pedidos que ya
     * no le corresponden.
     */
    @Transactional(readOnly = true)
    public boolean estaRevocado(JwtService.TokenValidado token) {
        if (estaRevocado(token.jti())) {
            return true;
        }
        return usuarioRepository.findTokensValidosDesde(token.principal().id())
                .map(desde -> LocalDateTime.ofInstant(token.emitidoEn(), clock.getZone()).isBefore(desde))
                .orElse(false);
    }

    @Transactional
    public void revocar(String jti, Instant expiraEn) {
        if (jti != null && !repository.existsById(jti)) {
            repository.save(new TokenRevocado(jti, expiraEn));
        }
    }

    @Transactional(readOnly = true)
    public boolean estaRevocado(String jti) {
        return jti != null && repository.existsById(jti);
    }

    /** Los vencidos ya no sirven de todos modos: se borran para que la tabla no crezca. */
    @Transactional
    public int limpiarVencidos() {
        return repository.borrarVencidos(clock.instant());
    }
}
