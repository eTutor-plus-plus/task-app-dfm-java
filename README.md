# eTutor Task-App: DFM

This application provides a REST interface for tasks of type **Dimensional Fact Model (DFM)**.

Students submit a DFM model in the supported textual notation. The model can contain facts with measures and descriptives, dimensions with hierarchies and levels, and fact-dimension connections. The submitted model is parsed and evaluated against the task solution. Line comments starting with `//` are ignored by the parser and do not affect the evaluation. Connections between hierarchy levels (`customer -[customercity]- city`, also `=[text]=` and `-[text]->`) and fact-dimension connections (`Sales -[soldat]- Time`) can carry a description; the description is part of the model, so it must match the solution. Depending on the task configuration, the complete model is compared structurally or individual evaluation criteria are checked for partial credit. Criteria can optionally allow partial solutions (chains of a dimension or hierarchy may be missing, at least one chain of the criterion has to be present and chains that are not part of the solution are rejected) or an incorrect fact class (only the name of the fact is checked). A criterion only checks the elements it describes: a fact without connections is checked for its name and fields, a fact with connections only for these connections (fact and dimension name, type, description, optionality), dimensions and hierarchies for their chains. Elements that the solution does not contain (e.g. an additional dimension or connection) are only rejected by a criterion whose fragment equals the whole solution; such a criterion is met only if the complete model equals the solution. Diagnostic feedback can include criterion-specific results and a PNG visualization of the submitted model (embedded as a base64 `<img>` in the feedback).

Names and connection descriptions are case-sensitive in parsing and grading. Keywords and markers must be lowercase, while reserved words cannot be used as fact, dimension or hierarchy names in any capitalization. Existing solutions and criteria may need updating when using the current development build of Core 1.17.0.

This project **can** be used as a template for new task apps. Replace the task type name with the name of your task type.

Task-App repositories should start with `task-app-` and end with the task type (e.g. `task-app-dfm`).

## Feedback

`DIAGNOSE` and `SUBMIT` award the same points, independently of the feedback level. `SUBMIT` never lists criterion results (neither configured criteria nor the whole-model result); it keeps the syntax status (including parser diagnostics as described below), the diagram and the overall verdict.

| Level | `DIAGNOSE` feedback |
| --- | --- |
| 0 | Syntax status only, plus a PNG of the submission if parsing succeeded. |
| 1 | Level 0 plus the overall verdict, parser diagnostics and generic criterion results (or a whole-model result without criteria). |
| 2 | Level 1 plus the affected input fragments (as at level 3, without solution fragments or syntax corrections) and one neutral general hint and example model per distinct error category of each failed criterion (or of the parser diagnostics). Hints for a wrong name and for elements that are not required have no example. |
| 3 | Level 1 plus the affected input and solution fragments instead of examples. Criteria select the relevant parts of the full solution. For parser errors, the excerpt and optional local syntax correction come exclusively from the submission, never from the solution. |

`RUN` never evaluates criteria or awards points; it returns only the syntax status and the diagram. At levels 1–3 it additionally echoes the input and shows parser diagnostics, without hints or solution fragments. Valid input produces a diagram in every mode and at every level.

Level 3 labels each comparison with its fact, dimension or hierarchy and shows the complete declaration. All
mistakes of the fact share one comparison with all its fields; without criteria it also contains all
fact-dimension connections. A criterion for a connection compares only the submitted connections to that
dimension with those of the criterion. A criterion for the whole solution shows the complete submission and
the complete solution in one comparison. A declaration that is missing in the submission is shown as not present.
Independent mistakes in dimensions or hierarchies are compared separately. A changed convergence or shared/cross reference can include a related path for context;
recursive links remain local. A missing hierarchy declaration is grouped with its affected references.
Only the branches selected by the criterion are shown, with spelling taken from the full solution.

## Development

In development environment, the API documentation is available at http://localhost:8081/docs.

For task administration, `POST /api/dfm/parse` checks a complete model and returns its graph.
`POST /api/dfm/parse-fragment` checks an evaluation-criterion fragment using the same rules as task creation
and returns HTTP 204 without a graph. Since Core 1.18.0, a fragment may omit the parts it refers to: the
`hierarchy` declarations of `{shared}`/`{cross}` references, and, if it consists of connections only, the fact and
the dimensions. Both accept `text/plain` up to 5000 characters and return all parse errors
with positions on HTTP 400, or an error on HTTP 413. Error messages follow `Accept-Language` (`de` or `en`).
Core 1.16.0 provides `code`, `endLine`, `endColumn`, `sourceFragment` and `suggestedCorrection` alongside
`message`, `line` and `column`. The end is exclusive; equal positions denote an insertion. Positions,
excerpts and repairs may be absent. Render source and corrections as plain text.

In order to run the application in development environment, the `dev` profile must be activated. 
This can be done by setting the environment variable `SPRING_PROFILES_ACTIVE` to `dev` or by setting the profile in the IDE run configuration.

See [CONTRIBUTING.md](CONTRIBUTING.md) for details.

## Docker

The image starts the JVM with `-Djava.awt.headless=true`, because the diagram in the feedback is rendered as PNG with Java2D. If diagrams show no text or fail to render in your base image, install a font package (e.g. `fontconfig` and `fonts-dejavu-core`).

Start a new instance of the application using Docker:

```bash
docker run -p 8090:8081 \ 
  -e SPRING_DATASOURCE_URL="jdbc:postgresql://postgres:5432/etutor_dfm" \
  -e SPRING_DATASOURCE_USERNAME=etutor_dfm \
  -e SPRING_DATASOURCE_PASSWORD=myPwd \
  -e SPRING_FLYWAY_USER=etutor_dfm_admin \
  -e SPRING_FLYWAY_PASSWORD=adPwd \
  -e CLIENTS_API_KEYS_0_NAME=task-administration \
  -e CLIENTS_API_KEYS_0_KEY=some-secret-key \
  -e CLIENTS_API_KEYS_0_ROLES_0=CRUD \
  -e CLIENTS_API_KEYS_0_ROLES_1=SUBMIT \
  -e CLIENTS_API_KEYS_1_NAME=moodle \
  -e CLIENTS_API_KEYS_1_KEY=another-secret-key \
  -e CLIENTS_API_KEYS_1_ROLES_0=SUBMIT \
  -e CLIENTS_API_KEYS_2_NAME=plagiarism-checker \
  -e CLIENTS_API_KEYS_2_KEY=key-for-reading-submissions \
  -e CLIENTS_API_KEYS_2_ROLES_0=READ_SUBMISSION \
  etutorplusplus/task-app-dfm
```

or with Docker Compose:

```yaml
version: '3.8'

services:
    task-app-dfm:
        image: etutorplusplus/task-app-dfm
        restart: unless-stopped
        ports:
            -   target: 8081
                published: 8090
        environment:
            SPRING_DATASOURCE_URL: jdbc:postgresql://postgres:5432/etutor_dfm
            SPRING_DATASOURCE_USERNAME: etutor_dfm
            SPRING_DATASOURCE_PASSWORD: myPwd
            SPRING_FLYWAY_USER: etutor_dfm_admin
            SPRING_FLYWAY_PASSWORD: adPwd
            CLIENTS_API_KEYS_0_NAME: task-administration
            CLIENTS_API_KEYS_0_KEY: some-secret-key
            CLIENTS_API_KEYS_0_ROLES_0: CRUD
            CLIENTS_API_KEYS_0_ROLES_1: SUBMIT
            CLIENTS_API_KEYS_1_NAME: moodle
            CLIENTS_API_KEYS_1_KEY: another-secret-key
            CLIENTS_API_KEYS_1_ROLES_0: SUBMIT
            CLIENTS_API_KEYS_2_NAME: plagiarism-checker
            CLIENTS_API_KEYS_2_KEY: key-for-reading-submissions
            CLIENTS_API_KEYS_2_ROLES_0: READ_SUBMISSION
```

### Environment Variables

In production environment, the application requires two database users:

* A database administrator user which has the permission to create the tables.
* A JPA user which has read/write access (`SELECT, INSERT, UPDATE, DELETE, TRUNCATE`) to the database tables.

> In development environment, one user will be used for both by default.

The users must be configured via environment variables. The clients have to be configured via environment variables as well (`X`/`Y` stands for a 0-based index).

| Variable                     | Description                                      |
|------------------------------|--------------------------------------------------|
| `SERVER_PORT`                | The server port.                                 |
| `SPRING_DATASOURCE_URL`      | JDBC-URL to the database                         |
| `SPRING_DATASOURCE_USERNAME` | The username of the JPA user.                    |
| `SPRING_DATASOURCE_PASSWORD` | The password of the JPA user.                    |
| `SPRING_FLYWAY_USER`         | The username of the database administrator user. |
| `SPRING_FLYWAY_PASSWORD`     | The password of the database administrator user. |
| `CLIENTS_API_KEYS_X_NAME`    | The name of the client.                          |
| `CLIENTS_API_KEYS_X_KEY`     | The API key of the client.                       |
| `CLIENTS_API_KEYS_X_ROLES_Y` | The role of the client.                          |
