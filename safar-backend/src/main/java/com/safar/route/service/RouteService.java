package com.safar.route.service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.safar.common.dto.PageResponse;
import com.safar.maps.OpenRouteServiceClient;
import com.safar.maps.dto.GoogleRouteDTO;
import com.safar.route.dto.*;
import com.safar.route.entity.RouteHistory;
import com.safar.route.repository.RouteHistoryRepository;
import com.safar.scoring.SafetyScoringEngine;
import com.safar.scoring.dto.ScoreResult;
import com.safar.user.entity.User;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

@Slf4j
@Service
@RequiredArgsConstructor
public class RouteService {
    
    private final OpenRouteServiceClient mapsClient;
    private final SafetyScoringEngine scoringEngine;
    private final RouteHistoryRepository routeHistoryRepository;
    private final ObjectMapper objectMapper;
    
    @Transactional
    public RouteAnalysisResponse analyzeRoutes(RouteAnalysisRequest request, User user) {
        log.info("Analyzing routes for user {}: {} -> {}", 
                user.getId(), request.getOrigin(), request.getDestination());
        
        List<GoogleRouteDTO> rawRoutes = mapsClient.getRouteAlternatives(
                request.getOrigin(),
                request.getDestination(),
                request.getTravelMode()
        );
        
        if (rawRoutes.isEmpty()) {
            log.warn("No routes found between {} and {}", request.getOrigin(), request.getDestination());
            return RouteAnalysisResponse.builder()
                    .analysisId(UUID.randomUUID())
                    .analyzedAt(Instant.now())
                    .routes(List.of())
                    .build();
        }
        
        // 1. Score each route
        LocalTime currentTime = LocalTime.now();
        List<ScoreRouteDTO> scoredRoutes = new ArrayList<>();
        
        for (GoogleRouteDTO rawRoute : rawRoutes) {
            ScoreResult score = scoringEngine.scoreRoute(rawRoute.getEncodedPolyline(), currentTime);
            
            ScoreRouteDTO scoredRoute = ScoreRouteDTO.builder()
                    .routeId(UUID.randomUUID())
                    .safetyScore(score.getSafetyScore())
                    .safetyLabel(ScoreRouteDTO.getSafetyLabel(score.getSafetyScore()))
                    .safetyColor(ScoreRouteDTO.getSafetyColor(score.getSafetyScore()))
                    .encodedPolyline(rawRoute.getEncodedPolyline())
                    .duration(ScoreRouteDTO.Duration.builder()
                            .value(rawRoute.getDurationSeconds())
                            .text(rawRoute.getDurationText())
                            .build())
                    .distance(ScoreRouteDTO.Distance.builder()
                            .value(rawRoute.getDistanceMeters())
                            .text(rawRoute.getDistanceText())
                            .build())
                    .dangerZones(score.getDangerZones())
                    .warnings(score.getWarnings())
                    .build();
            
            scoredRoutes.add(scoredRoute);
        }
        
        // 2. Sort by safety score (highest first)
        scoredRoutes.sort((a, b) -> Double.compare(b.getSafetyScore(), a.getSafetyScore()));
        
        int totalRoutes = scoredRoutes.size();
        double bestScore = scoredRoutes.get(0).getSafetyScore();
        
        // 3. Assign rank + style + comparison text
        for (int i = 0; i < totalRoutes; i++) {
            ScoreRouteDTO route = scoredRoutes.get(i);
            int rank = i + 1;
            
            route.setRank(rank);
            route.setRecommended(rank == 1);
            
            // Style based on RANK (not score) — guarantees visual difference
            route.setStyle(ScoreRouteDTO.getRouteStyle(rank, totalRoutes));
            
            // Comparison text: "X% safer/less safe than best route"
            if (rank == 1) {
                route.setComparisonText("Safest route available");
            } else {
                double diff = bestScore - route.getSafetyScore();
                double percentDiff = Math.round(diff * 1000.0) / 10.0;  // e.g., 0.03 → 3.0%
                if (percentDiff < 1.0) {
                    route.setComparisonText("Nearly as safe as best route");
                } else {
                    route.setComparisonText(String.format("%.1f%% less safe than recommended", percentDiff));
                }
            }
        }
        
        // 4. Save to history
        UUID analysisId = saveRouteHistory(request, scoredRoutes, user);
        
        log.info("Route analysis complete. {} routes. Best: {} ({}), Worst: {} ({})", 
                totalRoutes,
                scoredRoutes.get(0).getSafetyScore(),
                scoredRoutes.get(0).getStyle().getLineType(),
                scoredRoutes.get(totalRoutes - 1).getSafetyScore(),
                scoredRoutes.get(totalRoutes - 1).getStyle().getLineType());
        
        return RouteAnalysisResponse.builder()
                .analysisId(analysisId)
                .analyzedAt(Instant.now())
                .routes(scoredRoutes)
                .build();
    }
    
    private UUID saveRouteHistory(RouteAnalysisRequest request, 
                                  List<ScoreRouteDTO> routes, User user) {
        try {
            ScoreRouteDTO recommended = routes.isEmpty() ? null : routes.get(0);
            
            RouteHistory history = RouteHistory.builder()
                    .user(user)
                    .originLat(BigDecimal.valueOf(request.getOrigin().getLat()))
                    .originLng(BigDecimal.valueOf(request.getOrigin().getLng()))
                    .destLat(BigDecimal.valueOf(request.getDestination().getLat()))
                    .destLng(BigDecimal.valueOf(request.getDestination().getLng()))
                    .originAddress(request.getOrigin().getAddress())
                    .destAddress(request.getDestination().getAddress())
                    .selectedRoute(objectMapper.writeValueAsString(recommended))
                    .allRoutes(objectMapper.writeValueAsString(routes))
                    .safetyScore(recommended != null ? 
                            BigDecimal.valueOf(recommended.getSafetyScore()) : null)
                    .wasRecommended(true)
                    .travelMode(request.getTravelMode().name())
                    .build();
            
            history = routeHistoryRepository.save(history);
            return history.getId();
            
        } catch (JsonProcessingException e) {
            log.error("Failed to serialize route history", e);
            return UUID.randomUUID();
        }
    }
    
    public PageResponse<RouteHistoryDTO> getRouteHistory(UUID userId, int page, int size) {
        Page<RouteHistory> historyPage = routeHistoryRepository.findByUserIdOrderByCreatedAtDesc(
                userId, PageRequest.of(page, size));
        
        Page<RouteHistoryDTO> dtoPage = historyPage.map(this::mapToDTO);
        return PageResponse.from(dtoPage);
    }
    
    private RouteHistoryDTO mapToDTO(RouteHistory history) {
        return RouteHistoryDTO.builder()
                .id(history.getId())
                .originLat(history.getOriginLat().doubleValue())
                .originLng(history.getOriginLng().doubleValue())
                .destLat(history.getDestLat().doubleValue())
                .destLng(history.getDestLng().doubleValue())
                .originAddress(history.getOriginAddress())
                .destAddress(history.getDestAddress())
                .safetyScore(history.getSafetyScore() != null ? 
                        history.getSafetyScore().doubleValue() : null)
                .travelMode(history.getTravelMode())
                .createdAt(history.getCreatedAt())
                .build();
    }
}