# Project Architecture and Development Guidelines

## Project Overview

This project consists of a Go backend with a web frontend, as well as native Android and Wear OS applications.

The applications share workout-related functionality and communicate with the backend API.

## Backend and Web Frontend

The backend is written in Go. API endpoints and their related business logic are organized by resource under `internal/api/`.

### API Package Structure

Each resource has its own package:

```text
internal/api/<resource>/
├── api.go
├── <logic>.go
└── <resource>.templ
```

### `api.go` – Endpoint Definitions and HTTP Handlers

Each resource package defines an `API` struct. Its dependencies are dynamically injected by the custom router implementation in:

`internal/api/router/router.go`

The `API` struct also provides the HTTP handler methods referenced by route definitions.

Example:

```go
router.NewRoute(
    "CreateTokenPage",
    "GET",
    "/token/new",
    api.CreateTokenPage,
    router.Options{},
)
```

HTTP handler methods are responsible for:
- Parsing and validating request parameters and request bodies.
- Handling HTTP-specific concerns.
- Calling the appropriate business logic.
- Returning the appropriate HTTP response.

Keep HTTP handlers focused on request handling. Put actual business logic in separate Go files within the same resource package.

### Business Logic – Separate Go Files

Files other than `api.go` contain the actual business logic of the resource.

Choose descriptive filenames based on their functionality, such as `pai.go`, `create.go`, or similar.

## Frontend and Templates

The frontend uses [templ](https://templ.guide/) for server-rendered HTML.

Each API resource package can contain its corresponding `.templ` file for its UI implementation.

**Important:**
- Always edit the original `.templ` files.
- Never edit generated `*_templ.go` files directly.
- Generated Go files are maintained by the templ generator.

### TypeScript Modules

Frontend functionality can also be implemented using dynamically included TypeScript modules.

These modules can be included from templ using:

```templ
@utils.Module(...)
```

For details on how these modules are loaded and integrated, inspect:

`internal/api/utils/js.go`

Follow the existing implementation and conventions when adding or modifying TypeScript modules.

## Android Applications

The project contains native Android and Wear OS applications.

### Shared Android Module

Location: `android/shared/`

This module contains platform-independent functionality shared between the Android and Wear OS applications.

When implementing functionality needed by both applications, check whether it belongs in this shared module before duplicating code.

Keep platform-specific functionality in the respective application module.

### Wear OS Application

The Wear OS application is responsible for:
- Tracking workouts directly on the smartwatch.
- Collecting workout-related sensor data.
- Uploading recorded workouts to the backend API.

### Android Application

The Android application is responsible for:
- Displaying the web-based user interface inside a WebView.
- Providing GPS data to the Wear OS application when used as an external GPS source.

Keep in mind that the Android application and Wear OS application have different responsibilities, even though they share common functionality through `android/shared/`.

## Database

The project uses **MariaDB** as its relational database.

### Migrations

- Database migrations are located in `db/migrations/`.
- Migrations build upon each other and must be applied in version order.
- Migration files follow the version format `MAJOR.MINOR.PATCH.sql`, for example `0000.13.0.sql`.
- When creating a new migration, use the next minor version after the latest existing migration. For example, if the latest migration is `0000.13.0.sql`, the next one must be named `0000.14.0.sql`.
- Never modify existing migrations unless explicitly requested. Create a new migration instead.

### Database access from Go

- Prefer the database utilities provided in `internal/dbutils/dbutils.go` for all database operations.
- Do not use raw SQL queries when the existing database utilities can perform the operation.
- Follow the existing query-building patterns used throughout the codebase.
- Reuse the generated database models from `internal/models/`.

### Database models

- Models in `internal/models/` are generated from the database schema.
- They represent database tables and their columns directly, with a 1:1 mapping between model fields and database columns.
- Database column mappings are defined using the `dbColumn` struct tag.
- Do not manually change generated models. Modify the database schema through migrations and use the project's model-generation workflow instead.

Example of a database model:

```go
type Workout struct {
    Id int `json:"id" dbColumn:"Column:id,AutoIncrement,PrimaryKey"`
}
```

### Example database operation

Prefer the project's database utilities:

```go
sel := api.R().Db.Struct.Query(&workout)
sel.Where().Column(models.Workout_Id, "=", id).Add()

if err := api.R().Db.Struct.Update(&workout).Run(); err != nil {
    return errors.InternalError().Log("Failed to update city of workout %d", err, api, id)
}
```

Avoid introducing raw SQL queries or alternative database access libraries.

### Database tests

- Some tests require a running MySQL database.
- A local database container is provided for this purpose.
- Start the database container before running database-dependent tests using `make run-db`.
- Do not assume the database is already running.

## General Development Guidelines

- Follow the existing architecture and conventions of the relevant package or module.
- Before implementing changes, inspect related packages and existing implementations to understand established patterns.
- Keep HTTP request handling separate from business logic.
- Prefer descriptive filenames that reflect the functionality they implement.
- Reuse existing utilities and patterns instead of introducing alternative implementations.
- Keep platform-independent Android logic in `android/shared/`.
- Keep platform-specific functionality in the appropriate application module.
- Never modify generated files when an original source file exists.