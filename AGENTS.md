# Agent instructions

<!-- BEGIN TEAM-POLICY MANAGED BOOTSTRAP -->
This project follows the Team-Sneakymouse development policy, kept in a sibling checkout that `.team-policy/pointer.json` names.

The policy root is the first `local_candidates` path in the pointer, resolved from this project's root, that exists. If none exists, clone the pointer's `remote` into the first candidate with the developer's Git credentials and say so. Before implementation work (not for read-only investigation), run `git fetch` in the checkout, then fast-forward it to `origin/<track_branch>` if it is behind and clean; if the fetch fails or local changes block the fast-forward, report it and ask.

Before implementing, read `<policy-root>/README.md`. It is the policy index and says which documents apply to which kind of change. If the policy root can't be resolved or read, stop and report that instead of working from memory or another copy.

Build commands, architecture facts and recorded local exceptions in this file are authoritative for this repository. Where this file and the policy require incompatible actions, say so before expanding the work. Running checks and writing tests are separate decisions: a source edit does not by itself require a new test.
<!-- END TEAM-POLICY MANAGED BOOTSTRAP -->

For domain terminology, read `CONTEXT.md`.

What a single NPC is, sells, asks for or says is in the database, never in a commit: change it in the **Dev** database with `sneakynpcs.save_npc`, as `docs/npc-content.md` says. Read that document too before changing how NPCs are loaded, or the tables.

When changing currencies or cross-plugin commands, read `docs/integrations.md`.

When working on the NPC Screens (`/sneakynpcs opengui`, alias `opengui3`; the only NPC window), read `docs/HANDOFF.md` and check its status date against recent commits.
