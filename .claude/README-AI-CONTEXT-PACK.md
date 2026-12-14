# Festiva contributor tools

This checkout includes the context files and helper scripts. Start with the
[repository guide](../AGENTS.md) and [project overview](../docs/ai/PROJECT_OVERVIEW.md).
[CLAUDE.md](../CLAUDE.md) provides the entry point for Claude.

## Find the files for a change

- Use the [repository map](../docs/ai/REPO_MAP.md) to locate the relevant packages.
- Check the [change impact guide](../docs/ai/CHANGE_IMPACT_GUIDE.md) for related handlers, callbacks and tests.
- Read the [domain and state notes](../docs/ai/DOMAIN_AND_STATE.md) before changing a conversation flow.
- Choose a focused check from the [verification guide](../docs/ai/VERIFICATION.md).

From the repository root, run the [topic helper](../scripts/ai/print-hotspots.sh)
with a topic such as `reminder` to list the relevant source files.

```bash
./scripts/ai/print-hotspots.sh reminder
```

If you need a single context file, run
[`./scripts/ai/build-cloudy-context.sh`](../scripts/ai/build-cloudy-context.sh)
from the repository root. It writes `.ai/generated/cloudy-context.md`.
