package it.chalmers.gamma.clients;

import it.chalmers.gamma.access.ApiKeyId;
import it.chalmers.gamma.access.ApiKeyType;
import it.chalmers.gamma.platform.Id;
import it.chalmers.gamma.platform.Refusal;
import it.chalmers.gamma.platform.Text;
import it.chalmers.gamma.platform.db.Row;

/** A key that another service calls the public API with. The type says which part of the API. */
public record ApiKey(ApiKeyId id, String prettyName, Text description, ApiKeyType type) {

  /** To select from {@code g_api_key k JOIN g_text kt ON kt.text_id=k.description}. */
  static final String COLUMNS =
      "k.api_key_id,k.pretty_name AS key_name,k.key_type,kt.sv AS key_sv,kt.en AS key_en";

  static ApiKey read(Row row) {
    return new ApiKey(
        new ApiKeyId(row.uuid("api_key_id")),
        row.text("key_name"),
        new Text(row.text("key_sv"), row.text("key_en")),
        row.one(ApiKeyType.class, "key_type"));
  }

  /** The id in a request. */
  static ApiKeyId id(String text) {
    return new ApiKeyId(Id.parse(text, ApiKey::notFound));
  }

  static Refusal notFound() {
    return Refusal.notFound("This api key was not found.");
  }
}
