package com.safar.route.dto;

import com.safar.zone.dto.ZoneDTO;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.List;
import java.util.UUID;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class ScoreRouteDTO {
    private UUID routeId;
    private int rank;
    private boolean recommended;
    private double safetyScore;
    private String safetyLabel;
    private String safetyColor;
    private String encodedPolyline;
    private Duration duration;
    private Distance distance;
    private List<ZoneDTO> dangerZones;
    private List<String> warnings;

    // Rendering instructions for frontend
    private RouteStyle style;

    // How much safer/worse this route is compared to the best route
    private String comparisonText;

    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class Duration {
        private int value;
        private String text;
    }

    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class Distance {
        private int value;
        private String text;
    }

    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class RouteStyle {
        private String strokeColor;
        private int strokeWidth;
        private String lineType;       // "SOLID" or "DOTTED" or "DASHED"
        private int[] dashPattern;     // null for solid, [10,8] for dotted, [15,10] for dashed
        private double opacity;
    }

    public static String getSafetyColor(double score) {
        if (score >= 0.80) return "#22C55E";
        if (score >= 0.60) return "#EAB308";
        if (score >= 0.40) return "#F97316";
        return "#EF4444";
    }

    public static String getSafetyLabel(double score) {
        if (score >= 0.80) return "SAFE";
        if (score >= 0.60) return "MODERATE";
        if (score >= 0.40) return "UNSAFE";
        return "DANGER";
    }

    /**
     * RANK-BASED styling — guarantees visual difference between routes
     * regardless of how close their safety scores are.
     *
     * Even if scores are 0.92, 0.90, 0.88:
     *   Rank 1 → Blue solid thick      (BEST)
     *   Rank 2 → Yellow dotted medium   (MIDDLE)
     *   Rank 3 → Red solid thin         (WORST)
     *
     * If only 2 routes:
     *   Rank 1 → Blue solid
     *   Rank 2 → Red solid
     *
     * If only 1 route:
     *   Rank 1 → Blue solid (only option)
     */
    public static RouteStyle getRouteStyle(int rank, int totalRoutes) {
        // Only 1 route — show as recommended blue
        if (totalRoutes == 1) {
            return RouteStyle.builder()
                    .strokeColor("#2563EB")
                    .strokeWidth(7)
                    .lineType("SOLID")
                    .dashPattern(null)
                    .opacity(1.0)
                    .build();
        }

        // Only 2 routes — best is blue, worst is red
        if (totalRoutes == 2) {
            if (rank == 1) {
                return RouteStyle.builder()
                        .strokeColor("#2563EB")
                        .strokeWidth(7)
                        .lineType("SOLID")
                        .dashPattern(null)
                        .opacity(1.0)
                        .build();
            } else {
                return RouteStyle.builder()
                        .strokeColor("#EF4444")
                        .strokeWidth(4)
                        .lineType("DOTTED")
                        .dashPattern(new int[]{10, 8})
                        .opacity(0.7)
                        .build();
            }
        }

        // 3+ routes — best=blue solid, middle=yellow dotted, worst=red solid
        if (rank == 1) {
            // BEST ROUTE — Blue solid thick line (always on top)
            return RouteStyle.builder()
                    .strokeColor("#2563EB")
                    .strokeWidth(7)
                    .lineType("SOLID")
                    .dashPattern(null)
                    .opacity(1.0)
                    .build();
        } else if (rank == totalRoutes) {
            // WORST ROUTE — Red solid thin line
            return RouteStyle.builder()
                    .strokeColor("#EF4444")
                    .strokeWidth(4)
                    .lineType("SOLID")
                    .dashPattern(null)
                    .opacity(0.75)
                    .build();
        } else {
            // MIDDLE ROUTE(S) — Yellow/orange dotted line
            return RouteStyle.builder()
                    .strokeColor("#EAB308")
                    .strokeWidth(4)
                    .lineType("DOTTED")
                    .dashPattern(new int[]{10, 8})
                    .opacity(0.8)
                    .build();
        }
    }
}