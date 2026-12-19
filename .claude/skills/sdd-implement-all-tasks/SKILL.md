---
name: sdd-implement-all-tasks
description: Implement all pending tasks for a feature. Use when user wants to implement all tasks of a feature.
license: MIT License, Copyright (c) 2026 ti&m AG
---

Implement all tasks sequentially for a feature.

If no feature is specified, ask the user which feature to implement.

## Process

### 1. Gather context

Read the PRD from `.sdd/<feature-slug>/prd.md`.
Read the specified tasks from `.sdd/<feature-slug>/tasks.md`.

### 2. Implement next task

Spawn a sub-agent task `sdd-task-implementer` to implement the next task. Pass the file paths `.sdd/<feature-slug>/prd.md` and `.sdd/<feature-slug>/tasks.md` to the agent so it reads them directly rather than relying on a paraphrase.

### 3. Repeat

Repeat step 2. if there are still remaining tasks.

