package com.planmyevtrip.live;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

@Component
public class VoltChargeAdapter implements LiveAdapter {
    private static final Map<String, String> PLUGS = Map.of("CHADEMO", "CHAdeMO", "CCS2", "CCS2", "TYPE2", "Type 2",
            "TYPE1", "Type 1", "GBT", "GB/T", "SQ3P", "3-pin socket", "IND3P", "Industrial 3-pin");
    private final JsonMapper json;

    public VoltChargeAdapter(JsonMapper json) {
        this.json = json;
    }

    @Override
    public String sourceName() {
        return "VOLT Charge website";
    }

    @Override
    public Map<String, Reading> parse(byte[] body) {
        JsonNode root = json.readTree(body);
        if (!"success".equals(root.path("status").asString("")) || !root.path("data").isArray()) {
            throw new IllegalArgumentException("unexpected answer from VOLT Charge");
        }
        Map<String, Reading> out = new HashMap<>();
        for (JsonNode c : root.path("data")) {
            String id = c.path("id").asString("");
            if (id.isEmpty()) {
                continue;
            }
            List<Plug> plugs = new ArrayList<>();
            for (int i = 1; i <= 3; i++) {
                String type = PLUGS.get(c.path("ConnectorType" + i).asString("").toUpperCase());
                if (type != null) { // unused slots are "BLANK" yet still say "Available"
                    plugs.add(new Plug(type, status(c.path("ConnectorStatus" + i).asString(""))));
                }
            }
            out.put(id, new Reading(status(c.path("status").asString("")), List.copyOf(plugs)));
        }
        return out;
    }

    private static LiveStatus status(String raw) {
        return switch (raw.trim().toLowerCase()) {
            case "available" -> LiveStatus.AVAILABLE;
            case "occupied", "busy" -> LiveStatus.CHARGING;
            case "offline" -> LiveStatus.INOPERATIVE;
            default -> LiveStatus.UNKNOWN;
        };
    }
}
