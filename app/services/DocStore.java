package services;

import java.util.List;
import java.util.Map;

/** Where ClipUp saves its data. The real one is {@link JdbcDocStore}; tests use an in-memory one. */
public interface DocStore {

    /** One saved record. A null json means "delete it". */
    record Change(String kind, String id, String json) {}

    record Photo(String mime, byte[] data) {}

    /** All records of one kind, by id. */
    Map<String, String> loadAll(String kind);

    /** Saves several changes together: either all of them are saved, or none. */
    void apply(List<Change> changes);

    void putPhoto(String id, String mime, byte[] data);

    /** The photo, or null if there is none with that id. */
    Photo getPhoto(String id);
}
