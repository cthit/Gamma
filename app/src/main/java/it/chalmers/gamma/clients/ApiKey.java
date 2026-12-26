package it.chalmers.gamma.clients;

import it.chalmers.gamma.access.ApiKeyId;
import it.chalmers.gamma.access.ApiKeyType;
import it.chalmers.gamma.platform.Id;
import it.chalmers.gamma.platform.Refusal;
import it.chalmers.gamma.platform.Text;
import it.chalmers.gamma.platform.db.Row;

public record ApiKey(ApiKeyId id, String prettyName, Text description, ApiKeyType type) {

  static final String COLUMNS =
      "k.api_key_id,k.pretty_name AS key_name,k.key_type,kt.sv AS key_sv,kt.en AS key_en";

  static ApiKey read(Row row) {
    return new ApiKey(
        new ApiKeyId(row.uuid("api_key_id")),
        row.text("key_name"),
        new Text(row.text("key_sv"), row.text("key_en")),
        row.one(ApiKeyType.class, "key_type"));
  }

  static ApiKeyId id(String text) {
    return new ApiKeyId(Id.parse(text, ApiKey::notFound));
  }

  static Refusal notFound() {
    return Refusal.notFound("This api key was not found.");
  }
}
