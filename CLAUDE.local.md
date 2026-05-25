## Bash Command Rules

- **Flags before arguments:** Always place option flags before positional arguments. `git diff --stat HEAD file` not `git diff HEAD file --stat`.
- **Use `-C` for git CWD:** Use `git -C <dir> <command>` consistently. Never prepend `cd <dir> &&` to a git command.
- **POSIX paths in Bash:** The Bash tool runs in a POSIX shell (WSL/Git Bash). Use `/c/Users/eober/...` paths, never `C:\Users\eober\...`. Windows backslashes are escape characters in bash and will break quoting. `./gradlew` and other relative paths work fine. The dedicated file tools (Read, Edit, Write, Glob, Grep) accept Windows paths — only Bash requires POSIX paths.

