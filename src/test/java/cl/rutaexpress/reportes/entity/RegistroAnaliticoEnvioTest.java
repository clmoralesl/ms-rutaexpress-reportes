package cl.rutaexpress.reportes.entity;

import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDateTime;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

class RegistroAnaliticoEnvioTest {

    @Test
    void operadorEnBlanco_seNormalizaANull() {
        RegistroAnaliticoEnvio r = new RegistroAnaliticoEnvio(1L, "RE-1", "CREADO", LocalDateTime.now(), null, "  ", " ");
        assertNull(r.getUltimoOperadorEmail());
        assertNull(r.getUltimoOperadorRol());
    }

    @Test
    void leadTime_seRedondeaADosDecimales() {
        LocalDateTime creacion = LocalDateTime.of(2026, 12, 1, 10, 0);
        RegistroAnaliticoEnvio r = new RegistroAnaliticoEnvio(1L, "RE-1", "CREADO", creacion, null, null, null);
        r.actualizarTransicion("ENTREGADO", creacion.plusHours(2).plusMinutes(20), null, null);
        assertEquals(new BigDecimal("2.33"), r.getLeadTimeHoras());
    }
}
