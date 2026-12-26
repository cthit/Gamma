package it.chalmers.gamma.groups;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.entry;

import it.chalmers.gamma.rpc.v1.CreateSuperGroupTypeRequest;
import it.chalmers.gamma.rpc.v1.CreateSuperGroupTypeResponse;
import it.chalmers.gamma.rpc.v1.DeleteSuperGroupTypeRequest;
import it.chalmers.gamma.rpc.v1.DeleteSuperGroupTypeResponse;
import it.chalmers.gamma.rpc.v1.GetSuperGroupTypeRequest;
import it.chalmers.gamma.rpc.v1.GetSuperGroupTypeResponse;
import it.chalmers.gamma.rpc.v1.ListSuperGroupTypesRequest;
import it.chalmers.gamma.rpc.v1.SuperGroupRef;
import it.chalmers.gamma.rpc.v1.SuperGroupTypesServiceRpc;
import it.chalmers.gamma.testing.GammaTest;
import it.chalmers.gamma.testing.Refused;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class SuperGroupTypesTest extends GammaTest {

  private static final String USED_BY_SUPER_GROUPS =
      "Super groups still have this type. Change their type before deleting it.";
  private static final String USED_BY_API_KEYS =
      "API keys still use this type. Remove it from their settings before deleting it.";

  private SuperGroupTypesServiceRpc types;

  @BeforeEach
  void twoTypes() {
    this.given.superGroupType("society");
    this.given.superGroupType("board");
    this.types = signIn(this.given.admin("alice")).rpc(SuperGroupTypesServiceRpc.class);
  }

  @Test
  void aNewTypeIsListedInTheOrderOfTheAlphabet() {
    create("  committee ");

    assertThat(listed()).containsExactly("board", "committee", "society");
  }

  @Test
  void aTypeThatExistsIsNotCreatedAgain() {
    var refused = refused(() -> create("board"));

    assertThat(refused.code()).isEqualTo("invalid_argument");
    assertThat(refused.fields()).containsExactly(entry("type", "Type already exist"));
    assertThat(listed()).containsExactly("board", "society");
  }

  @Test
  void aTypeHasOnlySmallLetters() {
    var refused = refused(() -> create("Committee"));

    assertThat(refused.fields())
        .containsExactly(entry("type", "must be made using a-z, with length between 3-30"));
    assertThat(listed()).containsExactly("board", "society");
  }

  @Test
  void aTypeHasThreeToThirtyLetters() {
    create("a".repeat(3));
    create("a".repeat(30));

    for (int length : List.of(2, 31)) {
      assertThat(refused(() -> create("a".repeat(length))).fields()).containsOnlyKeys("type");
    }
  }

  @Test
  void aTypeShowsItsSuperGroups() {
    var styrit = given.superGroup("styrit", "board");
    given.superGroup("drawit", "society");

    assertThat(shown("board"))
        .isEqualTo(
            GetSuperGroupTypeResponse.newBuilder()
                .setType("board")
                .addSuperGroups(
                    SuperGroupRef.newBuilder()
                        .setId(styrit.toString())
                        .setPrettyName("styrit")
                        .setType("board"))
                .build());
  }

  @Test
  void aTypeThatDoesNotExistIsNotFound() {
    for (String type : List.of("committee", "Not a type")) {
      assertNotFound(refused(() -> shown(type)));
      assertNotFound(refused(() -> delete(type)));
    }
    assertThat(listed()).containsExactly("board", "society");
  }

  @Test
  void anUnusedTypeIsDeleted() {
    delete("board");

    assertThat(listed()).containsExactly("society");
  }

  @Test
  void aTypeThatSuperGroupsHaveIsNotDeleted() {
    given.superGroup("styrit", "board");
    given.apiKey("INFO", "board");

    assertUsed(refused(() -> delete("board")), USED_BY_SUPER_GROUPS);
  }

  @Test
  void aTypeThatApiKeysUseIsNotDeleted() {
    given.apiKey("INFO", "board");
    given.apiKey("ACCOUNT_SCAFFOLD", "society");

    assertUsed(refused(() -> delete("board")), USED_BY_API_KEYS);
    assertUsed(refused(() -> delete("society")), USED_BY_API_KEYS);
  }

  @Test
  void aTypeThatASuperGroupGetsWhileItIsDeletedIsKept() {
    UUID styrit = given.superGroup("styrit", "society");
    var refused =
        refused(() ->
            hold(
                    "UPDATE g_super_group SET super_group_type_name='board' WHERE super_group_id=?",
                    styrit)
                .during(() -> delete("board")));

    assertUsed(refused, USED_BY_SUPER_GROUPS);
  }

  @Test
  void aTypeThatAnApiKeyGetsWhileItIsDeletedIsKept() {
    given.apiKey("INFO", "society");
    var refused =
        refused(() ->
            hold("UPDATE g_api_key_to_super_group_type SET super_group_type_name='board'")
                .during(() -> delete("board")));

    assertUsed(refused, USED_BY_API_KEYS);
  }

  private CreateSuperGroupTypeResponse create(String type) {
    return types.createSuperGroupType(
        CreateSuperGroupTypeRequest.newBuilder().setType(type).build());
  }

  private DeleteSuperGroupTypeResponse delete(String type) {
    return types.deleteSuperGroupType(
        DeleteSuperGroupTypeRequest.newBuilder().setType(type).build());
  }

  private GetSuperGroupTypeResponse shown(String type) {
    return types.getSuperGroupType(GetSuperGroupTypeRequest.newBuilder().setType(type).build());
  }

  private List<String> listed() {
    return types
        .listSuperGroupTypes(ListSuperGroupTypesRequest.getDefaultInstance())
        .getTypesList();
  }

  private void assertUsed(Refused refused, String text) {
    assertThat(refused.code()).isEqualTo("failed_precondition");
    assertThat(refused.text()).isEqualTo(text);
    assertThat(listed()).containsExactly("board", "society");
  }

  private static void assertNotFound(Refused refused) {
    assertThat(refused.code()).isEqualTo("not_found");
    assertThat(refused.text()).isEqualTo("Super group type not found");
  }
}
