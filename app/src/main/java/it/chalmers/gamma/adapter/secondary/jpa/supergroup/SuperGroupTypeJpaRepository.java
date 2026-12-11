package it.chalmers.gamma.adapter.secondary.jpa.supergroup;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface SuperGroupTypeJpaRepository extends JpaRepository<SuperGroupTypeEntity, String> {

  @Query(
      value = "SELECT COUNT(*) FROM g_super_group WHERE super_group_type_name = :type",
      nativeQuery = true)
  long countSuperGroups(@Param("type") String type);

  /** The settings of API keys that name the type: info keys and account scaffold keys. */
  @Query(
      value =
          """
          SELECT (SELECT COUNT(*) FROM g_api_key_to_super_group_type
                  WHERE super_group_type_name = :type)
               + (SELECT COUNT(*) FROM g_api_key_account_scaffold_requires_managed
                  WHERE super_group_type_name = :type)
          """,
      nativeQuery = true)
  long countApiKeySettings(@Param("type") String type);
}
