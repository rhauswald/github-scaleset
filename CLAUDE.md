# Rules for work on github-scaleset

## Comments in code

A comment is not used for a fact that the code can express. These rules apply to main code, tests, scripts and build
files.

1. Before writing a comment, express the fact in code: rename, extract a method or constant, use a more precise type, or
   write a test.
2. A comment is allowed for a fact that the code cannot express:
   - the reason for a decision, including rejected alternatives
   - behaviour of external systems, for example a browser, an operating system or a protocol
   - constraints that the compiler does not check, for example thread rules or two files that must match
   - the contract of a public API, where the signature does not state it
   - references to a specification or a ticket
3. A comment that repeats the code is deleted.
4. If a comment explains what a name means, the name is changed and the comment is deleted.

When a file is edited, its existing comments are changed to follow these rules. There is no separate pass over the
repository.

A review checks the changed code against these rules and reports each violation as a finding. The finding names the
replacement in code, or states that the comment is deleted without replacement.

| Not | But |
|---|---|
| `/** Unique ID of the execution context of the main frame. */ String world;` | `String mainFrameExecutionContextId;` |
| `/** @param timeout in milliseconds */ void setTimeout(double timeout)` | `void setTimeout(Duration timeout)` |
| `/** @param session null for commands to the browser itself */ ask(null, method)` | `askBrowser(method)` |
| `// Only the fragment of the URL has changed` before `if (!answer.has("loaderId"))` | `boolean isNewDocument = answer.has("loaderId");` |
| `/** An HTTP request. */ interface Request` | `interface Request` |

Allowed comments:

| Comment | Fact that the code cannot express |
|---|---|
| `// In containers, /dev/shm is small. Chromium uses files instead.` | reason for an option |
| `/** Chromium executes commands in the order in which they are sent. */` | behaviour of an external system |
| `/** Called on the thread that reads the pipe. Must not wait for a response. */` | thread rule |
| `/** Returns the pages in the order in which they were opened. */` | contract of a public API |
