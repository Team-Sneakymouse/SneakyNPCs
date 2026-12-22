-- NPC content: one JSON document per NPC (docs/npc-content.md has its format), every version kept. Every client that
-- changes an NPC (the Dashboard, a person or an agent with database access) calls save_npc or delete_npc and never
-- writes the tables itself, so each change is in the history, can't overwrite a newer one, and reaches the game.
--
--   grant usage on schema sneakynpcs to <role>;
--   grant select on all tables in schema sneakynpcs to <role>;
--   grant execute on function sneakynpcs.save_npc(text, jsonb, bigint, text, text),
--       sneakynpcs.delete_npc(text, bigint, text, text) to <role>;
--
-- The functions check only that a document is shaped like one. The game reads the rest: what it can't use it leaves
-- out or, when the document is broken, it keeps the NPC's last working version. npc_status says which.

CREATE TABLE sneakynpcs.npc_revisions (
    id         bigint      GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    npc_id     text        NOT NULL,
    document   jsonb       NULL,      -- null: this revision deleted the NPC
    comment    text        NOT NULL,
    editor     text        NOT NULL,  -- who: 'dashboard:Dani', 'agent:rawb', 'import'
    created_at timestamptz NOT NULL DEFAULT now()
);
CREATE INDEX npc_revisions_by_npc ON sneakynpcs.npc_revisions (npc_id, id DESC);

CREATE TABLE sneakynpcs.npcs (
    -- Player data (reputation, stock, tills, finished quests) is stored under this id: it never changes.
    id         text        PRIMARY KEY CHECK (id ~ '^[A-Za-z0-9_]{1,64}$'),
    document   jsonb       NOT NULL,
    revision   bigint      NOT NULL REFERENCES sneakynpcs.npc_revisions (id),
    updated_at timestamptz NOT NULL DEFAULT now()
);
CREATE UNIQUE INDEX npcs_id_any_case ON sneakynpcs.npcs (lower(id));

-- What a server made of an NPC the last time it loaded it; written by the plugin only.
CREATE TABLE sneakynpcs.npc_status (
    server    text        NOT NULL,
    npc_id    text        NOT NULL,
    revision  bigint      NOT NULL,   -- the revision it tried to load
    loaded    boolean     NOT NULL,   -- false: broken, the server still runs the version before it, or none
    problems  jsonb       NOT NULL,   -- [{"path": "rows[2].offers[4]", "message": "..."}], also when loaded
    loaded_at timestamptz NOT NULL DEFAULT now(),
    PRIMARY KEY (server, npc_id)
);

-- What NPC documents can name on a server (items, currencies, portraits, ...); written by the plugin only.
CREATE TABLE sneakynpcs.catalogue (
    server     text        PRIMARY KEY,
    document   jsonb       NOT NULL,
    updated_at timestamptz NOT NULL DEFAULT now()
);

-- Raises 22023 unless the comment and editor label are usable and the transaction is READ COMMITTED: at a stricter level
-- a save would check the revision against a snapshot from before it got the lock.
CREATE FUNCTION sneakynpcs.check_edit(p_comment text, p_editor text) RETURNS void
LANGUAGE plpgsql SET search_path = pg_catalog, pg_temp AS $$
BEGIN
    IF current_setting('transaction_isolation') <> 'read committed' THEN
        RAISE EXCEPTION 'NPCs must be saved at READ COMMITTED, not %', upper(current_setting('transaction_isolation'))
            USING ERRCODE = 'invalid_parameter_value';
    END IF;
    IF p_comment IS NULL OR p_comment ~ '^[[:space:]]*$' OR char_length(p_comment) > 200 THEN
        RAISE EXCEPTION 'comment must be 1 to 200 characters' USING ERRCODE = 'invalid_parameter_value';
    END IF;
    IF p_editor IS NULL OR p_editor ~ '^[[:space:]]*$' OR octet_length(p_editor) > 100 THEN
        RAISE EXCEPTION 'editor must be 1 to 100 bytes' USING ERRCODE = 'invalid_parameter_value';
    END IF;
END
$$;

-- Stores p_document as NPC p_id. p_expected is the revision the edit started from, null for a new NPC.
-- Returns a status and the NPC's revision now:
--   ok         stored, and every server on this database told to reload this NPC (pg_notify 'sneakynpcs', the id)
--   unchanged  the stored document already equals p_document; nothing stored
--   conflict   the NPC isn't at p_expected (null revision: it doesn't exist); nothing stored
CREATE FUNCTION sneakynpcs.save_npc(p_id text, p_document jsonb, p_expected bigint, p_comment text, p_editor text)
RETURNS TABLE (status text, npc_revision bigint)
LANGUAGE plpgsql SECURITY DEFINER SET search_path = pg_catalog, pg_temp AS $$
DECLARE
    v_id text;
    v_revision bigint;
    v_document jsonb;
BEGIN
    PERFORM sneakynpcs.check_edit(p_comment, p_editor);
    IF p_id IS NULL OR p_id !~ '^[A-Za-z0-9_]{1,64}$' THEN
        RAISE EXCEPTION 'an NPC id is 1 to 64 letters, digits and _' USING ERRCODE = 'invalid_parameter_value';
    END IF;
    IF p_document IS NULL OR jsonb_typeof(p_document) <> 'object' OR p_document -> 'format' IS DISTINCT FROM '1'::jsonb
        OR jsonb_typeof(p_document -> 'rows') IS DISTINCT FROM 'array' THEN
        RAISE EXCEPTION 'document must be an object with format 1 and rows (an array)' USING ERRCODE = 'invalid_parameter_value';
    END IF;

    -- one save at a time, so two edits never both pass the check
    PERFORM pg_advisory_xact_lock(hashtextextended('sneakynpcs.npcs', 0));
    SELECT n.id, n.revision, n.document INTO v_id, v_revision, v_document
    FROM sneakynpcs.npcs n WHERE lower(n.id) = lower(p_id);
    IF v_revision IS DISTINCT FROM p_expected OR (v_id IS NOT NULL AND v_id <> p_id) THEN
        RETURN QUERY SELECT 'conflict'::text, v_revision;
        RETURN;
    END IF;
    IF v_document = p_document THEN
        RETURN QUERY SELECT 'unchanged'::text, v_revision;
        RETURN;
    END IF;

    INSERT INTO sneakynpcs.npc_revisions (npc_id, document, comment, editor)
    VALUES (p_id, p_document, p_comment, p_editor) RETURNING id INTO v_revision;
    INSERT INTO sneakynpcs.npcs (id, document, revision) VALUES (p_id, p_document, v_revision)
    ON CONFLICT (id) DO UPDATE SET document = excluded.document, revision = excluded.revision, updated_at = now();
    PERFORM pg_notify('sneakynpcs', p_id);
    RETURN QUERY SELECT 'ok'::text, v_revision;
END
$$;

-- Deletes NPC p_id at revision p_expected; its history stays, and so does what players have with it. Returns the
-- statuses of save_npc: ok (the revision of the deletion) or conflict.
CREATE FUNCTION sneakynpcs.delete_npc(p_id text, p_expected bigint, p_comment text, p_editor text)
RETURNS TABLE (status text, npc_revision bigint)
LANGUAGE plpgsql SECURITY DEFINER SET search_path = pg_catalog, pg_temp AS $$
DECLARE
    v_revision bigint;
BEGIN
    PERFORM sneakynpcs.check_edit(p_comment, p_editor);
    PERFORM pg_advisory_xact_lock(hashtextextended('sneakynpcs.npcs', 0));
    SELECT n.revision INTO v_revision FROM sneakynpcs.npcs n WHERE n.id = p_id;
    IF v_revision IS NULL OR v_revision IS DISTINCT FROM p_expected THEN
        RETURN QUERY SELECT 'conflict'::text, v_revision;
        RETURN;
    END IF;
    INSERT INTO sneakynpcs.npc_revisions (npc_id, document, comment, editor)
    VALUES (p_id, NULL, p_comment, p_editor) RETURNING id INTO v_revision;
    DELETE FROM sneakynpcs.npcs n WHERE n.id = p_id;
    PERFORM pg_notify('sneakynpcs', p_id);
    RETURN QUERY SELECT 'ok'::text, v_revision;
END
$$;

REVOKE EXECUTE ON FUNCTION sneakynpcs.check_edit(text, text) FROM PUBLIC;
REVOKE EXECUTE ON FUNCTION sneakynpcs.save_npc(text, jsonb, bigint, text, text) FROM PUBLIC;
REVOKE EXECUTE ON FUNCTION sneakynpcs.delete_npc(text, bigint, text, text) FROM PUBLIC;
