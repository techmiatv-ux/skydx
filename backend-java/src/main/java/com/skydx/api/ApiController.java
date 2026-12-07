package com.skydx.api;

import co.elastic.clients.elasticsearch.ElasticsearchClient;
import java.io.IOException;
import java.util.List;
import org.springframework.data.redis.connection.RedisConnection;
import org.springframework.data.redis.connection.RedisConnectionFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api")
public class ApiController {

    public record Health(String status, String database, String redis, String elasticsearch) {}

    public record Property(int id, String name, long price) {}

    private final JdbcTemplate jdbc;
    private final RedisConnectionFactory redis;
    private final ElasticsearchClient search;

    public ApiController(JdbcTemplate jdbc, RedisConnectionFactory redis, ElasticsearchClient search) {
        this.jdbc = jdbc;
        this.redis = redis;
        this.search = search;
    }

    @GetMapping("/health")
    public Health health() throws IOException {
        jdbc.queryForObject("SELECT 1", Integer.class);

        try (RedisConnection connection = redis.getConnection()) {
            connection.ping();
        }

        search.info();

        return new Health("healthy", "connected", "connected", "connected");
    }

    @GetMapping("/properties")
    public List<Property> properties() {
        return List.of(
                new Property(1, "Apartment District 7", 12_000_000),
                new Property(2, "House Thu Duc", 18_000_000));
    }
}
