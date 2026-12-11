package services;

import com.typesafe.config.Config;
import java.net.URI;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.sql.Connection;
import java.sql.Driver;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import javax.inject.Inject;
import javax.inject.Singleton;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Saves ClipUp's data in a SQL database.
 *
 * - With no DATABASE_URL set, it uses H2, a database that runs inside the app and
 *   keeps its data in the data/ folder. Nothing to install.
 * - With DATABASE_URL set (for example postgresql://user:password@host/dbname),
 *   it uses PostgreSQL. Use this when the site is online.
 */
@Singleton
public class JdbcDocStore implements DocStore {
    private static final Logger log = LoggerFactory.getLogger(JdbcDocStore.class);

    private final String url;
    private final Properties props = new Properties();
    private final Driver driver;
    private Connection conn;

    @Inject
    public JdbcDocStore(Config config) {
        String dbUrl = config.hasPath("clipup.databaseUrl") ? config.getString("clipup.databaseUrl").trim() : "";
        try {
            if (dbUrl.isEmpty()) {
                String file = config.hasPath("clipup.h2File") ? config.getString("clipup.h2File") : "data/clipup";
                Path p = Paths.get(file).toAbsolutePath();
                if (p.getParent() != null) Files.createDirectories(p.getParent());
                url = "jdbc:h2:file:" + p + ";MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE";
                driver = load("org.h2.Driver");
                log.info("ClipUp database: built-in H2 at {}", p);
            } else if (dbUrl.startsWith("jdbc:")) {
                url = dbUrl;
                driver = load(dbUrl.startsWith("jdbc:h2:") ? "org.h2.Driver" : "org.postgresql.Driver");
                log.info("ClipUp database: {}", dbUrl.replaceAll("password=[^&;]*", "password=***"));
            } else {
                // postgres://user:pass@host:port/db?sslmode=require
                URI u = URI.create(dbUrl);
                String info = u.getRawUserInfo();
                if (info != null) {
                    String[] up = info.split(":", 2);
                    props.setProperty("user", URLDecoder.decode(up[0], StandardCharsets.UTF_8));
                    if (up.length > 1) props.setProperty("password", URLDecoder.decode(up[1], StandardCharsets.UTF_8));
                }
                String port = u.getPort() > 0 ? ":" + u.getPort() : "";
                String query = u.getRawQuery() != null ? "?" + u.getRawQuery() : "";
                url = "jdbc:postgresql://" + u.getHost() + port + u.getRawPath() + query;
                driver = load("org.postgresql.Driver");
                log.info("ClipUp database: PostgreSQL at {}{}", u.getHost(), u.getRawPath());
            }
            init();
        } catch (Exception e) {
            throw new IllegalStateException("Could not open the ClipUp database: " + e.getMessage(), e);
        }
    }

    private Driver load(String cls) throws Exception {
        // Created directly (not through DriverManager) so it works with Play's class loaders.
        return (Driver) Class.forName(cls, true, getClass().getClassLoader()).getDeclaredConstructor().newInstance();
    }

    private synchronized Connection c() throws SQLException {
        if (conn == null || conn.isClosed() || !conn.isValid(3)) {
            if (conn != null) {
                try { conn.close(); } catch (SQLException ignored) { }
            }
            conn = driver.connect(url, props);
            if (conn == null) throw new SQLException("The database driver did not accept " + url);
            conn.setAutoCommit(true);
        }
        return conn;
    }

    private synchronized void init() throws SQLException {
        try (Statement s = c().createStatement()) {
            s.execute("create table if not exists docs (kind varchar(20) not null, id varchar(100) not null, "
                + "body text not null, primary key (kind, id))");
            s.execute("create table if not exists photos (id varchar(40) primary key, mime varchar(40) not null, "
                + "data bytea not null, created bigint not null)");
        }
    }

    @Override
    public synchronized Map<String, String> loadAll(String kind) {
        Map<String, String> out = new LinkedHashMap<>();
        try (PreparedStatement p = c().prepareStatement("select id, body from docs where kind = ?")) {
            p.setString(1, kind);
            try (ResultSet r = p.executeQuery()) {
                while (r.next()) out.put(r.getString(1), r.getString(2));
            }
        } catch (SQLException e) {
            throw new IllegalStateException("Could not read " + kind + " from the database", e);
        }
        return out;
    }

    @Override
    public synchronized void apply(List<Change> changes) {
        if (changes.isEmpty()) return;
        try {
            Connection cn = c();
            cn.setAutoCommit(false);
            try (PreparedStatement upd = cn.prepareStatement("update docs set body = ? where kind = ? and id = ?");
                 PreparedStatement ins = cn.prepareStatement("insert into docs (kind, id, body) values (?, ?, ?)");
                 PreparedStatement del = cn.prepareStatement("delete from docs where kind = ? and id = ?")) {
                for (Change ch : changes) {
                    if (ch.json() == null) {
                        del.setString(1, ch.kind());
                        del.setString(2, ch.id());
                        del.executeUpdate();
                        continue;
                    }
                    upd.setString(1, ch.json());
                    upd.setString(2, ch.kind());
                    upd.setString(3, ch.id());
                    if (upd.executeUpdate() == 0) {
                        ins.setString(1, ch.kind());
                        ins.setString(2, ch.id());
                        ins.setString(3, ch.json());
                        ins.executeUpdate();
                    }
                }
                cn.commit();
            } catch (SQLException e) {
                cn.rollback();
                throw e;
            } finally {
                cn.setAutoCommit(true);
            }
        } catch (SQLException e) {
            throw new IllegalStateException("Could not save to the database", e);
        }
    }

    @Override
    public synchronized void putPhoto(String id, String mime, byte[] data) {
        try (PreparedStatement p = c().prepareStatement("insert into photos (id, mime, data, created) values (?, ?, ?, ?)")) {
            p.setString(1, id);
            p.setString(2, mime);
            p.setBytes(3, data);
            p.setLong(4, System.currentTimeMillis());
            p.executeUpdate();
        } catch (SQLException e) {
            throw new IllegalStateException("Could not save the photo", e);
        }
    }

    @Override
    public synchronized Photo getPhoto(String id) {
        try (PreparedStatement p = c().prepareStatement("select mime, data from photos where id = ?")) {
            p.setString(1, id);
            try (ResultSet r = p.executeQuery()) {
                return r.next() ? new Photo(r.getString(1), r.getBytes(2)) : null;
            }
        } catch (SQLException e) {
            throw new IllegalStateException("Could not read the photo", e);
        }
    }
}
