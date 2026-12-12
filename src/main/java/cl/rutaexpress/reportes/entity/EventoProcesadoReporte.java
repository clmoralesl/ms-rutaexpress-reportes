package cl.rutaexpress.reportes.entity;

import jakarta.persistence.*;
import org.springframework.data.domain.Persistable;

import java.time.LocalDateTime;

@Entity
@Table(name = "EVENTOS_PROCESADOS_REPORTES")
public class EventoProcesadoReporte implements Persistable<String> {

    @Id
    @Column(name = "evento_id", nullable = false, length = 36)
    private String eventoId;

    @Column(name = "envio_id", nullable = false)
    private Long envioId;

    @Column(name = "fecha_procesado", nullable = false)
    private LocalDateTime fechaProcesado;

    @Transient
    private boolean nuevo = true;

    protected EventoProcesadoReporte() {
    }

    public EventoProcesadoReporte(String eventoId, Long envioId) {
        this.eventoId = eventoId;
        this.envioId = envioId;
        this.fechaProcesado = LocalDateTime.now();
    }

    @Override
    public String getId() {
        return eventoId;
    }

    @Override
    public boolean isNew() {
        return nuevo;
    }

    @PostLoad
    @PostPersist
    void marcarPersistido() {
        this.nuevo = false;
    }

    public Long getEnvioId() {
        return envioId;
    }

    public LocalDateTime getFechaProcesado() {
        return fechaProcesado;
    }
}
