package com.tanishmohanta.traceforge_ai.evidence;

import com.tanishmohanta.traceforge_ai.incident.IncidentEvent.Type;
import com.tanishmohanta.traceforge_ai.incident.IncidentService.Summary;
import java.time.*;
import java.util.*;
import java.util.regex.Pattern;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.MediaType;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import tools.jackson.databind.JsonNode;

@Component
public class TelemetryClient {
    private final RestClient http;
    private final String prom, loki, tempo;
    private static final Set<String> APPS = Set.of("order-service", "payment-service", "inventory-service");
    private static final Pattern ORDER = Pattern.compile("(?:orderId=|Reconcile order )([a-f0-9-]{36})");

    TelemetryClient(@Value("${evidence.prometheus:http://localhost:9390}") String prom,
                    @Value("${evidence.loki:http://localhost:3310}") String loki,
                    @Value("${evidence.tempo:http://localhost:3320}") String tempo) {
        this.prom = prom;
        this.loki = loki;
        this.tempo = tempo;
        var factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(1500);
        factory.setReadTimeout(3500);
        http = RestClient.builder().requestFactory(factory).build();
    }

    public record LogLine(Instant at, String service, String message, String orderId, String traceId, String exception) {}
    public record Span(String service, String operation, String peer, String httpStatus, boolean error, long durationMs) {}
    public record Trace(String traceId, List<Span> spans) {}
    public record Report(Type event, Instant from, Instant to, Map<String, String> sources,
                  Map<String, Double> metrics, List<LogLine> logs, List<Trace> traces) {}

    Report capture(Summary incident, Type type, Instant end) {
        Instant start = end.minusSeconds(120);
        var sources = new LinkedHashMap<String, String>();
        var metrics = new LinkedHashMap<String, Double>();
        List<LogLine> logs = new ArrayList<>();
        List<Trace> traces = new ArrayList<>();
        var report = new Report(type, start, end, sources, metrics, logs, traces);
        String app = incident.application();
        if (!APPS.contains(app)) {
            sources.put("collection", "unsupported service");
            return report;
        }
        try {
            String up = "up{job=\"commerce\",instance=\"" + app + ":8080\"}";
            metric(metrics, "up", up, end);
            metric(metrics, "minimumUp", "min_over_time(" + up + "[2m])", end);
            String match = "{application=\"" + app + "\",job=\"commerce\"";
            String signal = switch (incident.rule()) {
                case "CheckoutErrors" -> "sum(increase(http_server_requests_seconds_count" + match
                        + ",uri=\"/checkout\",status=~\"5..\"}[1m])) / sum(increase(http_server_requests_seconds_count"
                        + match + ",uri=\"/checkout\"}[1m]))";
                case "CheckoutLatency" -> "histogram_quantile(0.99,sum by(le)(rate(http_server_requests_seconds_bucket"
                        + match + ",uri=\"/checkout\"}[2m])))";
                case "HighHeapUsage" -> "sum(jvm_memory_used_bytes" + match + ",area=\"heap\"}) / sum(jvm_memory_max_bytes"
                        + match + ",area=\"heap\"} > 0)";
                case "DatabasePoolWaiting" -> "max(hikaricp_connections_pending" + match + "})";
                default -> null;
            };
            if (signal != null) metric(metrics, "ruleValue", signal, end);
            sources.put("prometheus", metrics.isEmpty() ? "empty" : "ok");
        } catch (RuntimeException ex) {
            sources.put("prometheus", "unavailable");
        }

        // Order is the caller of both downstream services. Only retain checkout messages and IDs.
        boolean opening = type == Type.INCIDENT_OPENED;
        String query = "{service_name=~\"order-service|" + app + "\"} "
                + (opening && Set.of("ServiceUnavailable", "CheckoutErrors").contains(incident.rule())
                ? "|~ \"Reconcile order |status=REVIEW\"" : "|~ \"orderId=|Reconcile order \"");
        try {
            JsonNode streams = get(loki + "/loki/api/v1/query_range?query={q}&start={s}&end={e}&limit=30",
                    query, start.toString(), end.toString()).at("/data/result");
            for (var stream : streams) {
                var labels = stream.path("stream");
                for (var row : stream.path("values")) {
                    String line = row.path(1).asString("");
                    var order = ORDER.matcher(line);
                    if (!order.find()) continue;
                    String trace = labels.path("trace_id").asString("");
                    String error = labels.path("exception_type").asString("");
                    Instant at = Instant.ofEpochSecond(0, Long.parseLong(row.path(0).asString()));
                    if (at.isBefore(incident.startsAt().minusSeconds(60))) continue;
                    logs.add(new LogLine(at,
                            labels.path("service_name").asString(), line.substring(0, Math.min(160, line.length())),
                            order.group(1), trace.matches("[a-f0-9]{32}") ? trace : "",
                            error.matches("[\\w.$]{1,160}") ? error : ""));
                }
            }
            logs.sort(Comparator.comparing(LogLine::at).reversed());
            if (logs.size() > 10) logs.subList(10, logs.size()).clear();
            sources.put("loki", logs.isEmpty() ? "empty" : "ok");
        } catch (RuntimeException ex) {
            sources.put("loki", "unavailable");
        }

        var ids = logs.stream().map(LogLine::traceId).filter(id -> !id.isEmpty()).distinct().limit(3).toList();
        for (var id : ids) {
            try {
                var spans = spans(get(tempo + "/api/traces/{id}", id));
                if (!spans.isEmpty()) traces.add(new Trace(id, spans));
            } catch (org.springframework.web.client.HttpClientErrorException.NotFound missing) {
                // A trace can be sampled out or no longer retained.
            } catch (RuntimeException ex) {
                sources.put("tempo", "unavailable");
            }
        }
        sources.putIfAbsent("tempo", ids.isEmpty() ? "no trace IDs" : traces.isEmpty() ? "empty"
                : traces.size() < ids.size() ? "partial" : "ok");
        return report;
    }

    private JsonNode get(String url, Object... args) {
        return http.get().uri(url, args).accept(MediaType.APPLICATION_JSON).retrieve().body(JsonNode.class);
    }

    private void metric(Map<String, Double> out, String name, String query, Instant at) {
        var result = get(prom + "/api/v1/query?query={q}&time={t}", query, at.toString()).at("/data/result");
        if (!result.isEmpty()) {
            double value = Double.parseDouble(result.at("/0/value/1").asString());
            if (Double.isFinite(value)) out.put(name, value);
        }
    }

    static List<Span> spans(JsonNode trace) {
        var spans = new ArrayList<Span>();
        for (var batch : trace.path("batches")) {
            String service = attribute(batch.path("resource"), "service.name");
            if (!APPS.contains(service)) continue;
            for (var scope : batch.path("scopeSpans")) {
                for (var span : scope.path("spans")) {
                    String peer = attribute(span, "server.address");
                    String route = attribute(span, "http.route");
                    if (!APPS.contains(peer) && !route.equals("/checkout")) continue;
                    long duration = Long.parseLong(span.path("endTimeUnixNano").asString())
                            - Long.parseLong(span.path("startTimeUnixNano").asString());
                    spans.add(new Span(service, span.path("name").asString(""), peer,
                            attribute(span, "http.response.status_code"),
                            span.at("/status/code").asString("").equals("STATUS_CODE_ERROR"), duration / 1_000_000));
                }
            }
        }
        return spans;
    }

    private static String attribute(JsonNode item, String name) {
        for (var attr : item.path("attributes")) {
            if (name.equals(attr.path("key").asString()))
                return attr.at("/value/stringValue").asString(attr.at("/value/intValue").asString(""));
        }
        return "";
    }
}
