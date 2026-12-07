package com.skydx.api;

import co.elastic.clients.elasticsearch.ElasticsearchClient;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import java.io.IOException;
import java.util.List;
import org.springframework.data.redis.connection.RedisConnection;
import org.springframework.data.redis.connection.RedisConnectionFactory;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api")
public class ApiController {
    public record Health(String status, String database, String redis, String elasticsearch) {}
    public record Property(long id, String name, String propertyType, String address,
                           long price, int bedrooms, String description) {}
    public record PropertyRequest(@NotBlank @Size(max = 200) String name,
                                  @NotBlank @Size(max = 40) String propertyType,
                                  @NotBlank @Size(max = 500) String address,
                                  @Min(0) long price, @Min(0) int bedrooms,
                                  @Size(max = 10000) String description) {}

    private final JdbcTemplate jdbc;
    private final RedisConnectionFactory redis;
    private final ElasticsearchClient search;
    private final RowMapper<Property> mapper = (rs, row) -> new Property(
            rs.getLong("id"), rs.getString("name"), rs.getString("property_type"),
            rs.getString("address"), rs.getLong("price"), rs.getInt("bedrooms"),
            rs.getString("description"));

    public ApiController(JdbcTemplate jdbc, RedisConnectionFactory redis, ElasticsearchClient search) {
        this.jdbc = jdbc;
        this.redis = redis;
        this.search = search;
    }

    @GetMapping("/health")
    public Health health() throws IOException {
        jdbc.queryForObject("SELECT 1", Integer.class);
        try (RedisConnection connection = redis.getConnection()) { connection.ping(); }
        search.info();
        return new Health("healthy", "connected", "connected", "connected");
    }

    @GetMapping("/properties")
    public List<Property> list() {
        return jdbc.query("SELECT * FROM properties ORDER BY created_at DESC, id DESC", mapper);
    }

    @GetMapping("/properties/{id}")
    public Property get(@PathVariable long id) { return find(id); }

    @PostMapping("/properties")
    @ResponseStatus(HttpStatus.CREATED)
    public Property create(@Valid @RequestBody PropertyRequest request) {
        return jdbc.queryForObject("""
                INSERT INTO properties (name, property_type, address, price, bedrooms, description)
                VALUES (?, ?, ?, ?, ?, ?) RETURNING *
                """, mapper, request.name().trim(), request.propertyType().trim(), request.address().trim(),
                request.price(), request.bedrooms(), request.description() == null ? "" : request.description().trim());
    }

    @PutMapping("/properties/{id}")
    public Property update(@PathVariable long id, @Valid @RequestBody PropertyRequest request) {
        Property updated = jdbc.query("""
                UPDATE properties SET name=?, property_type=?, address=?, price=?, bedrooms=?, description=?, updated_at=now()
                WHERE id=? RETURNING *
                """, mapper, request.name().trim(), request.propertyType().trim(), request.address().trim(),
                request.price(), request.bedrooms(), request.description() == null ? "" : request.description().trim(), id)
                .stream().findFirst().orElse(null);
        if (updated == null) throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Property not found");
        return updated;
    }

    @DeleteMapping("/properties/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void delete(@PathVariable long id) {
        if (jdbc.update("DELETE FROM properties WHERE id=?", id) == 0)
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Property not found");
    }

    private Property find(long id) {
        return jdbc.query("SELECT * FROM properties WHERE id=?", mapper, id).stream().findFirst()
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Property not found"));
    }
}
