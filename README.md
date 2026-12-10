# BeanExplorer5
Java Web Framework

[![Tests](https://github.com/DevelopmentOnTheEdge/be5/actions/workflows/run_tests_on_push_java_8.yaml/badge.svg)](https://github.com/DevelopmentOnTheEdge/be5/actions/workflows/run_tests_on_push_java_8.yaml)  [![Coverage Status](https://coveralls.io/repos/github/DevelopmentOnTheEdge/be5/badge.svg?branch=master)](https://coveralls.io/github/DevelopmentOnTheEdge/be5?branch=master) 

### Wiki
Be5    
https://github.com/DevelopmentOnTheEdge/be5/wiki

BE-SQL, metadata, Freemarker    
http://wiki.dote.ru    

### Frontend on React
https://github.com/DevelopmentOnTheEdge/be5-react


```sh
# Deploy whole project to local Nexus
mvn deploy
```

```sh
# Deploy whole project to Maven Central
mvn -DskipTests source:jar javadoc:jar deploy
```

## Form options

`TAG_LIST_ATTR` accepts a list or array of scalar choices, value/label pairs, or option
maps. Groovy lists work without a cast.

```groovy
TAG_LIST_ATTR: [[';', 'Semicolon'], [',', 'Comma']]
TAG_LIST_ATTR: [[value: ';', label: 'Semicolon'], [value: ',', label: 'Comma']]
TAG_LIST_ATTR: [[key: ';', value: 'Semicolon'], [id: ',', text: 'Comma']]
TAG_LIST_ATTR: [';': 'Semicolon', ',': 'Comma']
```

Java can use the same shapes with arrays, iterables, maps, or `Map.Entry` objects. Iteration
order determines display order. Option objects also accept `code` for the submitted value
and `title`, `name`, or `displayName` for the label. An option map with a recognized
value/label field combination is interpreted as one option. Use a list of explicit pairs
when the submitted values themselves are names such as `value` and `label`.
Groups supplied through `options`, `choices`, `items`, or `children` are displayed as a flat list.

## MCP server

Every be5 application that installs `CoreServletModule` exposes its queries and operations, its
database schema and read-only SQL to AI clients at `/api/mcp` (Model Context Protocol, streamable HTTP).

`execute_sql` is only for a user who may use the Query Builder: one with a role (current role) of the
query `Query Builder` of the entity `_system_` - its menu item, for `SystemDeveloper` by default. Other
users do not see it and get an error when they call it, so they get only the data that queries and
operations show them. The schema tools (`list_entities`, `get_entity_schema`, `get_entity_references`,
`list_db_columns`, `get_table_info` and the `schema://entities` resource) show the structure of the
database, not its rows, and are open to every user.

To give a role the Query Builder, and with it `execute_sql`, add the role to that query in the
application. For a role `GroupAdmin` (a role of the project), list the entity of the core module in
`project.yaml`:

```yaml
  modules:
  - core:
      entities:
      - _system_
```

and redefine the query in `src/meta/modules/core/_system_.yaml` (the other items of `_system_` stay):

```yaml
_system_:
  type: table
  displayName: System
  order: '91'
  primaryKey: _dummy_
  queries:
  - Query Builder:
      type: static
      roles: [SystemDeveloper, GroupAdmin]
      value: queryBuilder
```

The Query Builder itself (`/api/queryBuilder`) lets in the same users (`QueryBuilderAccess`).

An agent works with the application as its user does in the UI, with the user's roles:

| Tool | What it does |
|---|---|
| `list_queries` | The queries the user may open, grouped by entity, with their `shortDescription`. |
| `describe_query` | Parameters of a query, the entity whose columns filter it, its operations with their `shortDescription`, how many selected rows each needs and whether it asks for confirmation. |
| `execute_query` | One page of rows; the id of a row (`___ID`) is what an operation gets in `selectedRows`. |
| `get_operation_parameters` | The form of an operation (`getParameters`): fields, types, values, options, messages. Nothing is executed, not even an operation without parameters. Called again with the values so far after a `reloadOnChange` field changes. |
| `execute_operation` | Submits the form (`getParameters` with the values, then `invoke`). Values that are not accepted bring the form back with messages on the fields. The only tool that changes data. |
| `upload_file` | A one-time link to upload a file for a file field (see below). |

What a query or an operation is for is told to the agent by `shortDescription`, so fill it in:

```yaml
  queries:
  - Open orders:
      shortDescription: Orders not shipped yet, the oldest first
  operations:
  - Cancel:
      records: 2
      shortDescription: Cancels the selected orders and e-mails the customers
```

A query or an operation that agents must not use, even when the roles of the user allow it, is hidden from
them with `aiAccessible: false` (`true` by default): `list_queries` and `describe_query` leave it out, and the
other tools refuse it. The operations of such a query are refused too, as they are run from the query.
`aiAccessible: false` on the query `Query Builder` turns `execute_sql` off, but the Query Builder itself stays.

```yaml
  queries:
  - Salaries:
      roles: [Accountant]
      aiAccessible: false
  operations:
  - Pay:
      roles: [Accountant]
      aiAccessible: false
```

Operations run by an agent are written to the operation and event logs like any other.

### Files

A field of the type `Base64File` or `File` (as the UI decides from the simple class name) is shown as
`type: "file"` and takes:

- `{"fileId": "file_..."}` - a file uploaded by the link from `upload_file`. The user opens the link in a
  browser and chooses the file, or an agent with a shell sends it: `curl -F file=@report.pdf '<link>'`.
  The link works once within 15 minutes, the file can be used for an hour by its owner only.
- `{"name": "data.csv", "mimeType": "text/csv", "base64": "..."}` - a small file the agent has itself;
  `base64` may also be a `data:` URL. A model writes base64 slowly, so this is for some kilobytes.
- a list of these for several files.

A `Base64File` field gets a `Base64File`; any other one gets the file as in a multipart request of the UI:
the value is the file name and `getFileItem(name)` (or `FileUploadWrapper` from `request.getRawRequest()`)
gives the file. Files are logged by their names. The largest file accepted is set by the system property
`be5.mcp.files.maxSize` (bytes, 20 MB by default); a proxy in front of the application must accept such a
request body (nginx: `client_max_body_size`) for `/api/mcp`.

### A chatbot inside the application

An assistant built into the application - a chatbot driven by an external LLM that asks for tool calls -
runs them in-process with `ApplicationTools` (Guice-injected), as the user it talks to:

```java
@Inject ApplicationTools tools;

List<Map<String, Object>> definitions = tools.list();   // name, description, inputSchema, annotations
String system = ApplicationTools.INSTRUCTIONS;           // how the tools work together

// for each tool call of the LLM, in the request of the user:
ApplicationTools.Result result = tools.call(name, input); // input: a Map, or the JSON string
// back to the LLM: result.getText() as the tool result, result.isError() as its error flag
```

- The tools are the ones of `/api/mcp`: queries, operations, files and the schema tools for every user,
  `execute_sql` only for a user who may use the Query Builder (see above). `tools.list()` gives
  the tools of the current user (`tools.list(user)` in a thread of the chatbot's own);
  `ApplicationTools.INSTRUCTIONS` describes the tools of queries and operations.
- A call works with the user's current roles: `list_queries` and `describe_query` show only the
  queries and operations the user may open and run, the others are refused, and an operation is run
  only from a query the user may open. What the agent does is in the operation and event logs as the
  user's actions.
- A call runs as the logged-in user of the request. A chatbot answering in a thread of its own takes
  the user in the request (`UserInfoHolder.getLoggedUser()`) and calls `tools.call(user, name, input)`;
  there, files of the type `File` cannot be given and `upload_file` links are relative to the application.
- `tools.changesData(name)` is true for `execute_operation`: ask the user before running it, unless
  the user asked for this very action. The rows the tools return go to the LLM, and text in them can
  try to steer it - the rights of the user bound what it can do, the confirmation keeps writes the user's.
- `inputSchema` is a JSON schema: the `input_schema` of a Claude tool, the `parameters` of an OpenAI
  function.

### Authentication

A request to `/api/mcp` is authenticated by

- **OAuth 2.1** - for Claude Web / Desktop (*Connectors → Add custom connector* → `https://<host>/api/mcp`),
  Claude Code (`claude mcp add --transport http <name> https://<host>/api/mcp`, then `/mcp`) and other
  remote clients. The client registers itself and the user signs in with the be5 account; nothing is
  configured on the server. The authorization server is served at `/api/oauth`.
- **Basic** - `Authorization: Basic base64(user:password)` for clients with a static header.

Optional system properties:

| Property | Meaning |
|---|---|
| `be5.mcp.oauth.issuer` | Public URL of the authorization server, e.g. `https://example.org/api/oauth`. By default it is derived from `X-Forwarded-Host`/`X-Forwarded-Proto` or the `Host` header; set it when the proxy does not forward the public host. |
| `be5.mcp.oauth.clients` | Clients with a fixed id: `clientId=redirectUri1\|redirectUri2;clientId2=...`. |
| `be5.mcp.roles` | Comma-separated roles allowed to use MCP. By default any user that can log in. |
| `be5.mcp.files.maxSize` | The largest file an agent can give an operation, in bytes. 20 MB by default. |

ChatGPT, Claude Web and other remote clients can reconnect after a Be5 restart. Be5 stores
dynamic client registrations and hashes of issued access and refresh tokens in the application's
database. Existing deployments should apply the updated core schema with their usual
`mvn be5:sync` workflow before serving MCP requests. New databases get the tables during
schema creation. Connectors authorized before database-backed persistence was enabled
need to authorize once after upgrading.

Each connector has its own OAuth grant, even when both sign in as the same user. Be5 checks
the user's current roles on each bearer request. Token lifetimes still apply. Pending consent,
one-time authorization codes and uploaded files expire on restart.

## Usage with Claude

In order to have up-to-date skill from this project available for all user projects execute
```sh
ln -s `pwd`/.claude/skills/be5-dev ~/.claude/skills
```

## Usage with Codex

In order to have up-to-date skill from this project available for all user projects execute
```sh
mkdir -p ~/.agents/skills
ln -s `pwd`/.claude/skills/be5-dev ~/.agents/skills
```