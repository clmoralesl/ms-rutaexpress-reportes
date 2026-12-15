package cl.rutaexpress.reportes.dto;

import java.util.List;
import java.util.Map;

/**
 * Resumen operacional de un periodo.
 * leadTimePromedioHoras es null si no hay entregas y tasaCumplimiento es null si no hay envios cerrados.
 */
public record KpisResumenResponse(
        Double leadTimePromedioHoras,
        Double tasaCumplimiento,
        long totalEnvios,
        long totalActivos,
        long totalEntregados,
        long totalCancelados,
        Map<String, Long> distribucionPorEstado,
        List<VolumenHoraItem> volumenPorHora
) {
}
