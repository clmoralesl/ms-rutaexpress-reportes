package cl.rutaexpress.reportes.service;

import cl.rutaexpress.reportes.dto.EventoEnvioKafkaDTO;
import cl.rutaexpress.reportes.dto.KpisResumenResponse;
import cl.rutaexpress.reportes.repository.EventoProcesadoReporteRepository;
import cl.rutaexpress.reportes.repository.RegistroAnaliticoEnvioRepository;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.jdbc.AutoConfigureTestDatabase;
import org.springframework.boot.test.autoconfigure.orm.jpa.DataJpaTest;

import java.time.LocalDateTime;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;

@DataJpaTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
class ReportesIdempotenciaJpaTest {

    @Autowired
    private RegistroAnaliticoEnvioRepository registroRepository;

    @Autowired
    private EventoProcesadoReporteRepository eventoProcesadoRepository;

    private ReportesService service;

    @BeforeEach
    void setUp() {
        service = new ReportesService(registroRepository, eventoProcesadoRepository, new SimpleMeterRegistry());
    }

    @Test
    void eventoReentregadoTrasEntrega_noAlteraKpis() {
        UUID idCreado = UUID.randomUUID();
        LocalDateTime t0 = LocalDateTime.now().minusHours(3);
        service.procesarEvento(evento(idCreado, 501L, null, "CREADO", t0));
        service.procesarEvento(evento(UUID.randomUUID(), 501L, "EN_RUTA", "ENTREGADO", t0.plusHours(2)));
        KpisResumenResponse antes = service.obtenerKpis("historico");

        service.procesarEvento(evento(idCreado, 501L, null, "CREADO", t0));

        KpisResumenResponse despues = service.obtenerKpis("historico");
        assertEquals(1L, antes.totalEntregados());
        assertEquals(antes.totalEntregados(), despues.totalEntregados());
        assertEquals(antes.distribucionPorEstado(), despues.distribucionPorEstado());
        assertEquals(antes.leadTimePromedioHoras(), despues.leadTimePromedioHoras());
        assertEquals("ENTREGADO", registroRepository.findByEnvioId(501L).orElseThrow().getEstadoActual());
        assertEquals(2L, eventoProcesadoRepository.count());
    }

    private static EventoEnvioKafkaDTO evento(UUID id, long envioId, String anterior, String nuevo, LocalDateTime ts) {
        return new EventoEnvioKafkaDTO(id, envioId, "RE-102-" + envioId, anterior, nuevo,
                "operador@rutaexpress.cl", "OPERADOR", ts, Map.of("servicio", "Envio Express 24h"));
    }
}
