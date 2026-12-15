package cl.rutaexpress.reportes.repository;

import cl.rutaexpress.reportes.entity.RegistroAnaliticoEnvio;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.jdbc.AutoConfigureTestDatabase;
import org.springframework.boot.test.autoconfigure.orm.jpa.DataJpaTest;

import java.time.LocalDateTime;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

@DataJpaTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
class RegistroAnaliticoEnvioRepositoryTest {

    @Autowired
    private RegistroAnaliticoEnvioRepository repository;

    @Test
    void metricasOperadores_cuentaSoloRegistrosConOperador() {
        LocalDateTime hace1h = LocalDateTime.now().minusHours(1);
        repository.save(new RegistroAnaliticoEnvio(601L, "RE-102-601", "ENTREGADO", hace1h, "Express", "courier@rutaexpress.cl", "OPERADOR"));
        repository.save(new RegistroAnaliticoEnvio(602L, "RE-102-602", "CREADO", hace1h, "Express", "   ", null));
        repository.save(new RegistroAnaliticoEnvio(603L, "RE-102-603", "CREADO", hace1h, "Express", null, null));

        List<Object[]> filas = repository.metricasRendimientoOperadores();

        assertEquals(1, filas.size());
        assertEquals("courier@rutaexpress.cl", filas.get(0)[0]);
        assertEquals(1L, filas.get(0)[2]);
        assertEquals(1L, filas.get(0)[3]);
    }
}
