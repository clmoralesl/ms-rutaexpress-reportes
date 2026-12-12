package cl.rutaexpress.reportes.consumer;

import cl.rutaexpress.reportes.dto.EventoEnvioKafkaDTO;
import cl.rutaexpress.reportes.service.ReportesService;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.apache.kafka.clients.consumer.Consumer;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.clients.producer.ProducerConfig;
import org.apache.kafka.common.header.Header;
import org.apache.kafka.common.serialization.ByteArrayDeserializer;
import org.apache.kafka.common.serialization.StringDeserializer;
import org.apache.kafka.common.serialization.StringSerializer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.dao.TransientDataAccessResourceException;
import org.springframework.kafka.core.DefaultKafkaConsumerFactory;
import org.springframework.kafka.core.DefaultKafkaProducerFactory;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.support.KafkaHeaders;
import org.springframework.kafka.support.serializer.JsonSerializer;
import org.springframework.kafka.test.EmbeddedKafkaBroker;
import org.springframework.kafka.test.context.EmbeddedKafka;
import org.springframework.kafka.test.utils.KafkaTestUtils;
import org.springframework.test.annotation.DirtiesContext;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.timeout;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@SpringBootTest(properties = {
        "spring.kafka.bootstrap-servers=${spring.embedded.kafka.brokers}",
        "spring.kafka.consumer.group-id=reportes-dlt-test",
        "rutaexpress.kafka.reintentos.intervalo-ms=100",
        "rutaexpress.kafka.reintentos.maximo=2"
})
@EmbeddedKafka(partitions = 1, topics = {"shipments.events", "shipments.events.DLT"})
@DirtiesContext
class ReportesKafkaErrorHandlingIntegrationTest {

    @Autowired
    private EmbeddedKafkaBroker broker;

    @Autowired
    private ObjectMapper objectMapper;

    @MockBean
    private ReportesService reportesService;

    private KafkaTemplate<String, Object> productor;
    private KafkaTemplate<String, String> productorTexto;

    @BeforeEach
    void setUp() {
        Map<String, Object> props = new HashMap<>(KafkaTestUtils.producerProps(broker));
        JsonSerializer<Object> jsonSerializer = new JsonSerializer<>(objectMapper);
        jsonSerializer.setAddTypeInfo(false);
        productor = new KafkaTemplate<>(new DefaultKafkaProducerFactory<>(props, new StringSerializer(), jsonSerializer));

        Map<String, Object> propsTexto = new HashMap<>(KafkaTestUtils.producerProps(broker));
        propsTexto.put(ProducerConfig.KEY_SERIALIZER_CLASS_CONFIG, StringSerializer.class);
        propsTexto.put(ProducerConfig.VALUE_SERIALIZER_CLASS_CONFIG, StringSerializer.class);
        productorTexto = new KafkaTemplate<>(new DefaultKafkaProducerFactory<>(propsTexto));
    }

    @AfterEach
    void tearDown() {
        if (productor != null) {
            productor.destroy();
        }
        if (productorTexto != null) {
            productorTexto.destroy();
        }
    }

    @Test
    void falloPermanenteAgotaReintentosYPublicaEnDlt() throws Exception {
        when(reportesService.procesarEvento(any()))
                .thenThrow(new TransientDataAccessResourceException("caida-permanente-simulada"));
        try (Consumer<String, byte[]> dlt = lector(broker, "shipments.events.DLT")) {
            productor.send("shipments.events", "2031", evento(2031L, "op@rutaexpress.cl")).get();

            verify(reportesService, timeout(10_000).times(3)).procesarEvento(any());
            List<ConsumerRecord<String, byte[]>> enDlt = registrosConClave(dlt, "2031", Duration.ofSeconds(5));

            assertEquals(1, enDlt.size());
            ConsumerRecord<String, byte[]> r = enDlt.get(0);
            assertEquals("reportes-dlt-test", cabecera(r, KafkaHeaders.DLT_ORIGINAL_CONSUMER_GROUP));
            assertEquals("shipments.events", cabecera(r, KafkaHeaders.DLT_ORIGINAL_TOPIC));
            assertNotNull(r.headers().lastHeader(KafkaHeaders.DLT_ORIGINAL_OFFSET));
            assertTrue(cabecera(r, KafkaHeaders.DLT_EXCEPTION_STACKTRACE).contains("caida-permanente-simulada"));
            assertEquals(2031L, objectMapper.readTree(r.value()).get("envioId").asLong());
        }
    }

    @Test
    void falloPasajeroNoLlegaADlt() throws Exception {
        when(reportesService.procesarEvento(any()))
                .thenThrow(new TransientDataAccessResourceException("caida-pasajera-simulada"))
                .thenReturn(null);
        try (Consumer<String, byte[]> dlt = lector(broker, "shipments.events.DLT")) {
            productor.send("shipments.events", "2032", evento(2032L, "op@rutaexpress.cl")).get();

            verify(reportesService, timeout(10_000).times(2)).procesarEvento(any());
            assertTrue(registrosConClave(dlt, "2032", Duration.ofSeconds(3)).isEmpty());
            verify(reportesService, times(2)).procesarEvento(any());
        }
    }

    @Test
    void jsonInvalidoVaADltConBytesOriginales() throws Exception {
        try (Consumer<String, byte[]> dlt = lector(broker, "shipments.events.DLT")) {
            productorTexto.send("shipments.events", "2034", "{no-es-json").get();

            List<ConsumerRecord<String, byte[]>> enDlt = registrosConClave(dlt, "2034", Duration.ofSeconds(5));
            assertEquals(1, enDlt.size());
            assertEquals("{no-es-json", new String(enDlt.get(0).value(), StandardCharsets.UTF_8));
            verify(reportesService, never()).procesarEvento(any());
        }
    }

    private Consumer<String, byte[]> lector(EmbeddedKafkaBroker broker, String topico) {
        Map<String, Object> props = KafkaTestUtils.consumerProps("lector-" + UUID.randomUUID(), "false", broker);
        Consumer<String, byte[]> c = new DefaultKafkaConsumerFactory<>(props,
                new StringDeserializer(), new ByteArrayDeserializer()).createConsumer();
        broker.consumeFromAnEmbeddedTopic(c, topico);
        return c;
    }

    /** Registros con la clave dada durante toda la ventana (sirve para afirmar presencia y ausencia). */
    private List<ConsumerRecord<String, byte[]>> registrosConClave(Consumer<String, byte[]> c, String clave, Duration ventana) {
        List<ConsumerRecord<String, byte[]>> encontrados = new ArrayList<>();
        long fin = System.currentTimeMillis() + ventana.toMillis();
        while (System.currentTimeMillis() < fin) {
            c.poll(Duration.ofMillis(200)).forEach(r -> {
                if (clave.equals(r.key())) {
                    encontrados.add(r);
                }
            });
        }
        return encontrados;
    }

    private static String cabecera(ConsumerRecord<?, ?> r, String nombre) {
        Header h = r.headers().lastHeader(nombre);
        return h == null ? null : new String(h.value(), StandardCharsets.UTF_8);
    }

    private EventoEnvioKafkaDTO evento(long envioId, String email) {
        return new EventoEnvioKafkaDTO(UUID.randomUUID(), envioId, "RE-103-" + envioId, null, "CREADO",
                email, "OPERADOR", LocalDateTime.of(2026, 12, 12, 10, 0, 0), Map.of());
    }
}
