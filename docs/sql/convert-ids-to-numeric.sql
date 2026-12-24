-- One-time conversion of text community and user ids to numeric platform ids.
--
-- Run once against the offers database BEFORE deploying the version that uses numeric ids:
-- Hibernate (ddl-auto: update) does not change the type of an existing column.
-- A new, empty database does not need this script.
--
--   1. Back up the database and stop the service.
--   2. Fill in the two maps below. Plain numbers need no entry.
--   3. psql -v ON_ERROR_STOP=1 -d mana_community_offers -f convert-ids-to-numeric.sql
--
-- Everything happens in one transaction. An id without a mapping stops the script, names the
-- id, and leaves the database unchanged. Running it again after success changes nothing.

BEGIN;

CREATE TEMP TABLE community_id_map (old_id text PRIMARY KEY, new_id bigint NOT NULL) ON COMMIT DROP;
CREATE TEMP TABLE user_id_map      (old_id text PRIMARY KEY, new_id bigint) ON COMMIT DROP;

-- INSERT INTO community_id_map VALUES ('comm-mana-residency', <community.id>), ('comm-green-valley', <community.id>);
-- INSERT INTO user_id_map      VALUES ('user-sandeep', <app_user.id>);

-- Placeholders the old code wrote when it did not know the user: these become empty.
INSERT INTO user_id_map VALUES ('admin', NULL), ('admin-1', NULL);

-- Coupons marked ALL are open to every community, which is now an empty community_id.
UPDATE community_coupons SET community_id = NULL WHERE community_id::text = 'ALL';

DO $$
DECLARE
    col      record;
    unmapped text;
BEGIN
    FOR col IN
        SELECT c.table_schema, c.table_name, c.column_name,
               CASE WHEN c.column_name = 'community_id' THEN 'community_id_map' ELSE 'user_id_map' END AS map
        FROM information_schema.columns c
        JOIN information_schema.tables t USING (table_schema, table_name)
        WHERE c.table_schema = current_schema()
          AND t.table_type = 'BASE TABLE'
          AND c.table_name <> 'flyway_schema_history'
          AND c.column_name IN ('community_id', 'resident_user_id', 'owner_user_id', 'created_by_user_id', 'approved_by_user_id', 'verified_by_user_id', 'settled_by_user_id')
          AND c.data_type <> 'bigint'
        ORDER BY c.table_name, c.column_name
    LOOP
        EXECUTE format('ALTER TABLE %I.%I ALTER COLUMN %I TYPE text USING %I::text',
                       col.table_schema, col.table_name, col.column_name, col.column_name);
        EXECUTE format('UPDATE %I.%I t SET %I = m.new_id::text FROM %I m WHERE t.%I = m.old_id',
                       col.table_schema, col.table_name, col.column_name, col.map, col.column_name);
        EXECUTE format('SELECT string_agg(DISTINCT %I, '', '') FROM %I.%I WHERE %I !~ ''^-?[0-9]+$''',
                       col.column_name, col.table_schema, col.table_name, col.column_name) INTO unmapped;
        IF unmapped IS NOT NULL THEN
            RAISE EXCEPTION '%.% has ids missing from %: %', col.table_name, col.column_name, col.map, unmapped;
        END IF;
        EXECUTE format('ALTER TABLE %I.%I ALTER COLUMN %I TYPE bigint USING %I::bigint',
                       col.table_schema, col.table_name, col.column_name, col.column_name);
    END LOOP;
END $$;

-- Offers list their target communities as comma-separated ids. NULL still means every community,
-- and an empty list still means none.
DO $$
DECLARE
    unmapped text;
BEGIN
    SELECT string_agg(DISTINCT trim(x), ', ') INTO unmapped
    FROM community_offers o, unnest(string_to_array(o.target_community_ids, ',')) x
    WHERE trim(x) !~ '^-?[0-9]*$' AND NOT EXISTS (SELECT 1 FROM community_id_map m WHERE m.old_id = trim(x));
    IF unmapped IS NOT NULL THEN
        RAISE EXCEPTION 'community_offers.target_community_ids has ids missing from community_id_map: %', unmapped;
    END IF;
    UPDATE community_offers o
    SET target_community_ids = (
        SELECT string_agg(COALESCE(m.new_id::text, trim(x.id)), ',' ORDER BY x.pos)
        FROM unnest(string_to_array(o.target_community_ids, ',')) WITH ORDINALITY AS x(id, pos)
        LEFT JOIN community_id_map m ON m.old_id = trim(x.id))
    WHERE o.target_community_ids ~ '[^0-9,]';
END $$;

COMMIT;
