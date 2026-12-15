package cl.rutaexpress.reportes.service;

import cl.rutaexpress.reportes.dto.*;
import cl.rutaexpress.reportes.entity.RegistroAnaliticoEnvio;
import cl.rutaexpress.reportes.repository.EventoProcesadoReporteRepository;
import cl.rutaexpress.reportes.repository.RegistroAnaliticoEnvioRepository;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Captor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.LocalDateTime;
import java.util.*;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class ReportesServiceTest {

    @Mock
    private RegistroAnaliticoEnvioRepository repository;

    @Mock
    private EventoProcesadoReporteRepository eventoProcesadoRepository;

    @Captor
    private ArgumentCaptor<RegistroAnaliticoEnvio> captor;

    private SimpleMeterRegistry meterRegistry;
    private ReportesService service;

    @BeforeEach
    void setUp() {
        meterRegistry = new SimpleMeterRegistry();
        service = new ReportesService(repository, eventoProcesadoRepository, meterRegistry);
    }

    @Test
    @DisplayName("Procesar evento CREADO: crea nuevo registro analitico")
    void testProcesarEventoCreado() {
        UUID eventoId = UUID.randomUUID();
        Map<String, Object> detalles = Map.of("servicio", "Envio Express 24h");
        LocalDateTime fecha = LocalDateTime.now().minusHours(2);

        EventoEnvioKafkaDTO dto = new EventoEnvioKafkaDTO(
                eventoId,
                101L,
                "RE-ANL-101",
                null,
                "CREADO",
                "operador@rutaexpress.cl",
                "OPERADOR",
                fecha,
                detalles
        );

        when(repository.findByEnvioId(101L)).thenReturn(Optional.empty());
        when(repository.save(any(RegistroAnaliticoEnvio.class))).thenAnswer(invocation -> invocation.getArgument(0));

        RegistroAnaliticoEnvio resultado = service.procesarEvento(dto);

        assertNotNull(resultado);
        verify(repository, times(1)).save(captor.capture());
        RegistroAnaliticoEnvio guardado = captor.getValue();
        assertEquals(101L, guardado.getEnvioId());
        assertEquals("CREADO", guardado.getEstadoActual());
        assertEquals("Envio Express 24h", guardado.getServicioNombre());
        assertNull(guardado.getLeadTimeHoras());
    }

    @Test
    @DisplayName("Procesar evento ENTREGADO: calcula Lead Time en horas")
    void testProcesarEventoEntregadoCalculaLeadTime() {
        LocalDateTime creacion = LocalDateTime.now().minusHours(5);
        RegistroAnaliticoEnvio existente = new RegistroAnaliticoEnvio(
                102L,
                "RE-ANL-102",
                "EN_RUTA",
                creacion,
                "Envio Mismo Dia",
                "courier@rutaexpress.cl",
                "COURIER"
        );

        LocalDateTime entrega = LocalDateTime.now();
        EventoEnvioKafkaDTO dto = new EventoEnvioKafkaDTO(
                UUID.randomUUID(),
                102L,
                "RE-ANL-102",
                "EN_RUTA",
                "ENTREGADO",
                "courier@rutaexpress.cl",
                "COURIER",
                entrega,
                Collections.emptyMap()
        );

        when(repository.findByEnvioId(102L)).thenReturn(Optional.of(existente));
        when(repository.save(any(RegistroAnaliticoEnvio.class))).thenAnswer(invocation -> invocation.getArgument(0));

        RegistroAnaliticoEnvio resultado = service.procesarEvento(dto);

        assertNotNull(resultado);
        assertEquals("ENTREGADO", resultado.getEstadoActual());
        assertNotNull(resultado.getLeadTimeHoras());
        assertTrue(resultado.getLeadTimeHoras().doubleValue() >= 4.9 && resultado.getLeadTimeHoras().doubleValue() <= 5.1,
                "El Lead Time debe ser de aproximadamente 5.0 horas");
    }

    @Test
    @DisplayName("Obtener KPIs: calcula correctamente agregados, tasa y distribucion")
    void testObtenerKpis() {
        when(repository.calcularLeadTimePromedioDesde(any(LocalDateTime.class))).thenReturn(4.256);

        List<Object[]> conteoEstados = new ArrayList<>();
        conteoEstados.add(new Object[]{"CREADO", 10L});
        conteoEstados.add(new Object[]{"ACEPTADO", 5L});
        conteoEstados.add(new Object[]{"EN_BODEGA", 15L});
        conteoEstados.add(new Object[]{"EN_RUTA", 20L});
        conteoEstados.add(new Object[]{"ENTREGADO", 95L});
        conteoEstados.add(new Object[]{"CANCELADO", 5L});

        when(repository.contarPorEstadoDesde(any(LocalDateTime.class))).thenReturn(conteoEstados);

        RegistroAnaliticoEnvio envioMock = new RegistroAnaliticoEnvio(
                1L, "RE-1", "CREADO", LocalDateTime.now(), "Express", "op@mail.cl", "OP"
        );
        when(repository.findByFechaCreacionGreaterThanEqualOrderByFechaCreacionAsc(any(LocalDateTime.class)))
                .thenReturn(List.of(envioMock));

        KpisResumenResponse kpis = service.obtenerKpis("ultimas24h");

        assertNotNull(kpis);
        assertEquals(4.26, kpis.leadTimePromedioHoras());
        assertEquals(95.0, kpis.tasaCumplimiento()); // 95 / (95 + 5) * 100
        assertEquals(150L, kpis.totalEnvios());
        assertEquals(50L, kpis.totalActivos()); // 10 + 5 + 15 + 20
        assertEquals(95L, kpis.totalEntregados());
        assertEquals(5L, kpis.totalCancelados());
        assertFalse(kpis.volumenPorHora().isEmpty());
    }

    @Test
    @DisplayName("Obtener KPIs: sin envios cerrados no informa tasa ni lead time")
    void kpisSinEnviosCerradosNoInformanTasaNiLeadTime() {
        when(repository.calcularLeadTimePromedioDesde(any(LocalDateTime.class))).thenReturn(null);
        when(repository.contarPorEstadoDesde(any(LocalDateTime.class)))
                .thenReturn(List.<Object[]>of(new Object[]{"CREADO", 3L}));

        KpisResumenResponse kpis = service.obtenerKpis("ultimas24h");

        assertNull(kpis.tasaCumplimiento());
        assertNull(kpis.leadTimePromedioHoras());
        assertEquals(3L, kpis.totalEnvios());
    }

    @Test
    @DisplayName("Obtener KPIs: con cancelados y sin entregados la tasa es 0")
    void kpisConCanceladosYSinEntregadosInformanTasaCero() {
        when(repository.contarPorEstadoDesde(any(LocalDateTime.class)))
                .thenReturn(List.<Object[]>of(new Object[]{"CREADO", 1L}, new Object[]{"CANCELADO", 1L}));

        assertEquals(0.0, service.obtenerKpis("historico").tasaCumplimiento());
    }

    @Test
    @DisplayName("Obtener Top Servicios: retorna ranking ordenado con porcentajes")
    void testObtenerTopServicios() {
        List<Object[]> ranking = new ArrayList<>();
        ranking.add(new Object[]{"Envio Express 24h", 60L});
        ranking.add(new Object[]{"Envio Estandar 48h", 40L});

        when(repository.rankingServiciosDesde(any(LocalDateTime.class))).thenReturn(ranking);

        List<TopServicioResponse> resultado = service.obtenerTopServicios("ultimos7dias");

        assertNotNull(resultado);
        assertEquals(2, resultado.size());
        assertEquals("Envio Express 24h", resultado.get(0).servicioNombre());
        assertEquals(60L, resultado.get(0).cantidadEnvios());
        assertEquals(60.0, resultado.get(0).porcentajeTotal());
        assertEquals(40.0, resultado.get(1).porcentajeTotal());
    }

    @Test
    @DisplayName("Obtener Rendimiento Couriers: calcula tasa de exito")
    void testObtenerRendimientoCouriers() {
        List<Object[]> metricas = new ArrayList<>();
        metricas.add(new Object[]{"courier1@rutaexpress.cl", "COURIER", 50L, 45L, 5L});

        when(repository.metricasRendimientoOperadores()).thenReturn(metricas);

        List<RendimientoCourierResponse> resultado = service.obtenerRendimientoCouriers();

        assertNotNull(resultado);
        assertEquals(1, resultado.size());
        assertEquals("courier1@rutaexpress.cl", resultado.get(0).usuarioEmail());
        assertEquals(50L, resultado.get(0).totalGestionados());
        assertEquals(45L, resultado.get(0).totalEntregados());
        assertEquals(90.0, resultado.get(0).tasaExito()); // 45 / 50 * 100
    }

    @Test
    @DisplayName("C16: Evento con envioId existente y otro codigo no sobrescribe registro y registra metrica")
    void eventoConOtroCodigoNoSobrescribeRegistro() {
        RegistroAnaliticoEnvio existente = new RegistroAnaliticoEnvio(
                105L,
                "RTX-2026-000105",
                "CREADO",
                LocalDateTime.now().minusHours(1),
                "Envio Express",
                "operador@rutaexpress.cl",
                "OPERADOR"
        );

        EventoEnvioKafkaDTO dtoInconsistente = new EventoEnvioKafkaDTO(
                UUID.randomUUID(),
                105L,
                "RE-ANL-TEST-105",
                "CREADO",
                "ENTREGADO",
                "falso@rutaexpress.cl",
                "OPERADOR",
                LocalDateTime.now(),
                Collections.emptyMap()
        );

        when(repository.findByEnvioId(105L)).thenReturn(Optional.of(existente));

        RegistroAnaliticoEnvio resultado = service.procesarEvento(dtoInconsistente);

        assertNotNull(resultado);
        assertEquals("RTX-2026-000105", resultado.getCodigoSeguimiento());
        assertEquals("CREADO", resultado.getEstadoActual());
        assertEquals("operador@rutaexpress.cl", resultado.getUltimoOperadorEmail());
        verify(repository, never()).save(any());

        double count = meterRegistry.get("reportes.eventos.inconsistentes")
                .tag("tipo", "envio_id_con_otro_codigo")
                .counter()
                .count();
        assertEquals(1.0, count);
    }

    @Test
    void eventoSinEventoId_seRechazaSinEscribir() {
        EventoEnvioKafkaDTO dto = new EventoEnvioKafkaDTO(null, 701L, "RE-102-701", null, "CREADO",
                "op@rutaexpress.cl", "OPERADOR", LocalDateTime.now(), Map.of());
        assertThrows(IllegalArgumentException.class, () -> service.procesarEvento(dto));
        verify(repository, never()).save(any());
        verify(eventoProcesadoRepository, never()).save(any());
        assertEquals(1.0, meterRegistry.counter("reportes.eventos.rechazados", "motivo", "sin_evento_id").count());
    }

    @Test
    void eventoYaProcesado_noModificaRegistro() {
        UUID id = UUID.randomUUID();
        when(eventoProcesadoRepository.existsById(id.toString())).thenReturn(true);
        service.procesarEvento(new EventoEnvioKafkaDTO(id, 702L, "RE-102-702", "CREADO", "ENTREGADO",
                "op@rutaexpress.cl", "OPERADOR", LocalDateTime.now(), Map.of()));
        verify(repository, never()).save(any());
        verify(eventoProcesadoRepository, never()).save(any());
    }

    @Test
    void eventoInconsistente_seRegistraComoProcesado() {
        UUID id = UUID.randomUUID();
        RegistroAnaliticoEnvio existente = new RegistroAnaliticoEnvio(703L, "RE-102-703", "CREADO",
                LocalDateTime.now().minusHours(1), null, null, null);
        when(repository.findByEnvioId(703L)).thenReturn(Optional.of(existente));
        service.procesarEvento(new EventoEnvioKafkaDTO(id, 703L, "RE-OTRO-703", "CREADO", "ACEPTADO",
                "op@rutaexpress.cl", "OPERADOR", LocalDateTime.now(), Map.of()));
        verify(repository, never()).save(any());
        verify(eventoProcesadoRepository).save(argThat(e -> e.getId().equals(id.toString())));
    }

    @Test
    void eventoSinNombreDeServicio_noInventaUnServicio() {
        Map<String, Object> nombreNulo = new java.util.HashMap<>();
        nombreNulo.put("servicio", null);
        List<Map<String, Object>> casos = new ArrayList<>();
        casos.add(null);
        casos.add(Map.of("servicioId", 2));
        casos.add(Map.of("servicio", " "));
        casos.add(nombreNulo);
        when(repository.findByEnvioId(705L)).thenReturn(Optional.empty());
        when(repository.save(any())).thenAnswer(inv -> inv.getArgument(0));

        for (Map<String, Object> detalles : casos) {
            RegistroAnaliticoEnvio r = service.procesarEvento(new EventoEnvioKafkaDTO(UUID.randomUUID(), 705L,
                    "RE-705", null, "CREADO", null, null, LocalDateTime.now(), detalles));
            assertEquals("Servicio no informado", r.getServicioNombre(), "detalles=" + detalles);
        }
    }

    @Test
    void servicioLargo_seRecortaACien() {
        when(repository.findByEnvioId(704L)).thenReturn(Optional.empty());
        when(repository.save(any())).thenAnswer(inv -> inv.getArgument(0));
        RegistroAnaliticoEnvio r = service.procesarEvento(new EventoEnvioKafkaDTO(UUID.randomUUID(), 704L,
                "RE-102-704", null, "CREADO", null, null, LocalDateTime.now(), Map.of("servicio", "S".repeat(150))));
        assertEquals(100, r.getServicioNombre().length());
    }
}
