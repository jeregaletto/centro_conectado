package com.centroconectado.api.security;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Date;
import java.util.UUID;

import javax.crypto.SecretKey;

import org.springframework.stereotype.Service;

import com.centroconectado.api.config.AppProperties;
import com.centroconectado.api.usuarios.Rol;
import com.centroconectado.api.usuarios.Usuario;

import io.jsonwebtoken.Claims;
import io.jsonwebtoken.JwtException;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.io.Decoders;
import io.jsonwebtoken.security.Keys;

@Service
public class JwtService {

    private static final String CLAIM_USUARIO = "usr";
    private static final String CLAIM_ROL = "rol";
    private static final String CLAIM_SECTOR = "sec";
    /** Solo en tokens que no son de sesión. Un token con este claim nunca autentica un request. */
    private static final String CLAIM_TIPO = "tipo";
    private static final String CLAIM_ALCANCE = "alc";
    private static final String TIPO_DESBLOQUEO_AREA = "desbloqueo-area";
    private static final String ALCANCE_LECTURA = "lectura";

    private final SecretKey key;
    private final int expiracionHoras;
    private final Clock clock;

    public JwtService(AppProperties props, Clock clock) {
        byte[] bytes = Decoders.BASE64.decode(props.jwt().secret());
        if (bytes.length < 32) {
            throw new IllegalStateException("app.jwt.secret debe tener al menos 32 bytes (256 bits) en base64");
        }
        this.key = Keys.hmacShaKeyFor(bytes);
        this.expiracionHoras = props.jwt().expiracionHoras();
        this.clock = clock;
    }

    public TokenEmitido emitir(Usuario usuario) {
        Instant ahora = clock.instant();
        // Después de un cambio de área o de rol, los tokens valen desde el segundo siguiente
        // (tokens_validos_desde): el nuevo se emite con esa fecha para no caer en el mismo segundo que los viejos.
        if (usuario.getTokensValidosDesde() != null) {
            Instant desde = usuario.getTokensValidosDesde().atZone(clock.getZone()).toInstant();
            if (desde.isAfter(ahora)) {
                ahora = desde;
            }
        }
        Instant expira = ahora.plus(expiracionHoras, ChronoUnit.HOURS);
        String token = Jwts.builder()
                .id(UUID.randomUUID().toString())
                .subject(String.valueOf(usuario.getId()))
                .claim(CLAIM_USUARIO, usuario.getUsuario())
                .claim(CLAIM_ROL, usuario.getRol().name())
                .claim(CLAIM_SECTOR, usuario.getSector().getId())
                .issuedAt(Date.from(ahora))
                .expiration(Date.from(expira))
                .signWith(key)
                .compact();
        return new TokenEmitido(token, expira);
    }

    /**
     * @throws JwtException si el token es inválido, está vencido o fue alterado.
     */
    public UsuarioAutenticado validar(String token) {
        return validarToken(token).principal();
    }

    /**
     * Como validar(), pero devuelve también el id del token (jti) y su vencimiento, para poder revocarlo.
     * @throws JwtException si el token es inválido, está vencido o fue alterado.
     */
    public TokenValidado validarToken(String token) {
        Claims claims = Jwts.parser()
                .verifyWith(key)
                .clock(() -> Date.from(clock.instant()))
                .build()
                .parseSignedClaims(token)
                .getPayload();
        if (claims.get(CLAIM_TIPO) != null) {
            throw new JwtException("No es un token de sesión");
        }
        Object sector = claims.get(CLAIM_SECTOR);
        if (!(sector instanceof Number sectorId)) {
            throw new JwtException("Token sin sector");
        }
        UsuarioAutenticado principal = new UsuarioAutenticado(
                Long.valueOf(claims.getSubject()),
                claims.get(CLAIM_USUARIO, String.class),
                Rol.valueOf(claims.get(CLAIM_ROL, String.class)),
                sectorId.longValue());
        if (claims.getId() == null || claims.getId().isBlank()) {
            throw new JwtException("Token sin id");
        }
        Date emitido = claims.getIssuedAt();
        if (emitido == null) {
            throw new JwtException("Token sin fecha de emisión");
        }
        return new TokenValidado(principal, claims.getId(), emitido.toInstant(), claims.getExpiration().toInstant());
    }

    /**
     * Token corto para ver un área ajena en solo lectura: firmado con la misma clave, atado a la persona y al área,
     * y con un claim de tipo que lo separa de los de sesión (no sirve para autenticar, y uno de sesión no sirve
     * como desbloqueo).
     */
    public TokenEmitido emitirDesbloqueoArea(Long usuarioId, Long sectorId, Duration duracion) {
        Instant ahora = clock.instant();
        Instant expira = ahora.plus(duracion);
        String token = Jwts.builder()
                .id(UUID.randomUUID().toString())
                .subject(String.valueOf(usuarioId))
                .claim(CLAIM_TIPO, TIPO_DESBLOQUEO_AREA)
                .claim(CLAIM_ALCANCE, ALCANCE_LECTURA)
                .claim(CLAIM_SECTOR, sectorId)
                .issuedAt(Date.from(ahora))
                .expiration(Date.from(expira))
                .signWith(key)
                .compact();
        return new TokenEmitido(token, expira);
    }

    /**
     * @throws JwtException si el token es inválido, está vencido, fue alterado o no es un desbloqueo de área de
     *                      solo lectura.
     */
    public DesbloqueoArea validarDesbloqueoArea(String token) {
        Claims claims = Jwts.parser()
                .verifyWith(key)
                .clock(() -> Date.from(clock.instant()))
                .build()
                .parseSignedClaims(token)
                .getPayload();
        if (!TIPO_DESBLOQUEO_AREA.equals(claims.get(CLAIM_TIPO, String.class))
                || !ALCANCE_LECTURA.equals(claims.get(CLAIM_ALCANCE, String.class))) {
            throw new JwtException("No es un desbloqueo de área");
        }
        if (!(claims.get(CLAIM_SECTOR) instanceof Number sectorId) || claims.getSubject() == null
                || claims.getExpiration() == null) {
            throw new JwtException("Desbloqueo incompleto");
        }
        return new DesbloqueoArea(Long.valueOf(claims.getSubject()), sectorId.longValue());
    }

    public record DesbloqueoArea(Long usuarioId, Long sectorId) {
    }

    public record TokenEmitido(String token, Instant expiraEn) {
    }

    public record TokenValidado(UsuarioAutenticado principal, String jti, Instant emitidoEn, Instant expiraEn) {
    }
}
