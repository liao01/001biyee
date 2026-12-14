from tests.scripts.mysql_migration_harness import MigrationSpec


POST_CATEGORIES_MIGRATION = MigrationSpec(
    name="post_categories",
    apply_variable="apply_post_category_migration",
    schema_prefix="lyw_post_category_migration_test",
)

POST_LOCATION_COMPATIBILITY_MIGRATION = MigrationSpec(
    name="post_location_compatibility",
    apply_variable="apply_post_location_compatibility_migration",
    schema_prefix="lyw_post_location_migration_test",
)

MEMBER_EMAIL_IDENTITY_MIGRATION = MigrationSpec(
    name="member_email_identity",
    apply_variable="apply_member_email_identity_migration",
    schema_prefix="lyw_member_identity_migration_test",
)

ITINERARY_CORE_MIGRATION = MigrationSpec(
    name="itinerary_core",
    apply_variable="apply_itinerary_core_migration",
    schema_prefix="lyw_itinerary_core_migration_test",
)

ITINERARY_PLANNING_MIGRATION = MigrationSpec(
    name="itinerary_planning",
    apply_variable="apply_itinerary_planning_migration",
    schema_prefix="lyw_itinerary_planning_migration_test",
)

ITINERARY_DAILY_MAP_MIGRATION = MigrationSpec(
    name="itinerary_daily_map",
    apply_variable="apply_itinerary_daily_map_migration",
    schema_prefix="lyw_itinerary_daily_map_migration_test",
)

ITINERARY_PUBLICATION_MIGRATION = MigrationSpec(
    name="itinerary_publication",
    apply_variable="apply_itinerary_publication_migration",
    schema_prefix="lyw_itinerary_publication_migration_test",
)

ITINERARY_BOOKING_REFERENCE_MIGRATION = MigrationSpec(
    name="itinerary_booking_reference",
    apply_variable="apply_itinerary_booking_reference_migration",
    schema_prefix="lyw_itinerary_booking_reference_migration_test",
)

ITINERARY_COLLABORATION_MIGRATION = MigrationSpec(
    name="itinerary_collaboration",
    apply_variable="apply_itinerary_collaboration_migration",
    schema_prefix="lyw_itinerary_collaboration_migration_test",
)

ITINERARY_EXPENSES_MIGRATION = MigrationSpec(
    name="itinerary_expenses",
    apply_variable="apply_itinerary_expenses_migration",
    schema_prefix="lyw_itinerary_expenses_migration_test",
)

ITINERARY_EXECUTION_MIGRATION = MigrationSpec(
    name="itinerary_execution",
    apply_variable="apply_itinerary_execution_migration",
    schema_prefix="lyw_itinerary_execution_migration_test",
)

ITINERARY_TRAVELOGUE_MIGRATION = MigrationSpec(
    name="itinerary_travelogue",
    apply_variable="apply_itinerary_travelogue_migration",
    schema_prefix="lyw_itinerary_travelogue_migration_test",
)

OPERATIONS_MIGRATION = MigrationSpec(
    name="operations",
    apply_variable="apply_operations_migration",
    schema_prefix="lyw_operations_migration_test",
)

TRAVEL_PREFERENCE_MIGRATION = MigrationSpec(
    name="travel_preference",
    apply_variable="apply_travel_preference_migration",
    schema_prefix="lyw_travel_preference_migration_test",
)

CONTENT_MODERATION_MIGRATION = MigrationSpec(
    name="content_moderation",
    apply_variable="apply_content_moderation_migration",
    schema_prefix="lyw_content_moderation_migration_test",
)

COMMENT_MODERATION_VERSION_MIGRATION = MigrationSpec(
    name="comment_moderation_version",
    apply_variable="apply_comment_moderation_version_migration",
    schema_prefix="lyw_comment_moderation_version_migration_test",
)

COPY_SOURCE_MIGRATION = MigrationSpec(
    name="itinerary_copy_source",
    apply_variable="apply_itinerary_copy_source_migration",
    schema_prefix="lyw_itinerary_copy_source_migration_test",
)

CONTENT_GOVERNANCE_MIGRATION = MigrationSpec(
    name="content_governance",
    apply_variable="apply_content_governance_migration",
    schema_prefix="lyw_content_governance_migration_test",
)
