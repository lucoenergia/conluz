# Conluz

![Build & Test](https://github.com/lucoenergia/conluz/actions/workflows/java_ci_with_gradle.yml/badge.svg)

Welcome to Conluz, the energy community management application!

Conluz is a robust application designed for the efficient management of an energy community. This platform enables the administration of community members and their corresponding supply points. Functioning as an API-driven solution, Conluz facilitates the retrieval of consumption data for each supply point, production data from the energy plant, and real-time electricity prices.

The application focuses on seamless interaction with the underlying infrastructure through a RESTful API, offering a streamlined and programmatic approach to community energy management.

## Features

- **Member Management:** Easily manage community members and their associated information.
- **Supply Point Administration:** Efficiently handle points of supplies within the energy network.
- **Consumption Data Visualization:** Retrieve consumption data for each supply point to understand energy usage patterns.
- **Production Metrics Monitoring:** Track real-time data on energy production metrics from the plant.
- **Electricity Price Information:** Stay informed about current electricity prices for better decision-making.

## Getting Started

### Prerequisites

- Java 17+

### Configuration

#### JWT secret key

   The JWT secret key must be provided to be able to run the application and make calls to its API.

   You have to provide the secret key as an environment variable called `CONLUZ_JWT_SECRET_KEY`

   ```
   export CONLUZ_JWT_SECRET_KEY="AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA="
   ```

   The secret key must be compatible with [HMAC-SHA algorithms](https://datatracker.ietf.org/doc/html/rfc7518#section-3.2) and must have a length of 256 bits (32 bytes) or more.

   > **Note:**
   >
   > You can use the class `org.lucoenergia.conluz.infrastructure.shared.security.JwtSecretKeyGenerator` to generate a random JWT secret key.

#### Data storage
1. **PostgreSQL database**

Conluz uses a relational database mainly to store information about users and supplies.

So, to be able to use it, you need to have up and running a PostgreSQL database. 

You don't need to do an extra effort of creating all the table manually, because Conluz will do that for you during its bootstrap. Every time the app starts, will apply all the necessary changes to the database transparently using [Liquibase](https://www.liquibase.org/) changesets. Liquibase 5 is licensed under the [Functional Source License (FSL-1.1-ALv2)](https://fsl.software/), not under an OSI-approved licence; see [ADR-0011](docs/architecture/adr/0011-use-liquibase-5-under-the-functional-source-license.md).

> **Note:**
>
> To have a PostgreSQL database up and running in a few seconds, you can use the sanitized reference example `deploy/docker-compose.example.yml`. This file will do automatically all the configurations required transparently.
> Navigate to the `deploy` folder, copy `.env.example` to `.env` and fill it in, then execute `docker compose -f docker-compose.example.yml up -d`

2. **InfluxDB database**

Conluz uses InfluxDB as a time series database to store consumption, production and energy prices data gathered from different sources like datadis.es, Shelly meters or Huawei inverters.

### Installation

1. Clone the repository:

   ```bash
   git clone https://github.com/lucoenergia/conluz.git
   cd conluz
   ```

2. Build the application

    ```bash
   ./gradlew build
    ```

3. Configure Postgres database

#### New Postgres installation

To have a PostgreSQL database up and running in a few seconds, you can use the sanitized reference example `deploy/docker-compose.example.yml`. This file will do automatically all the configurations required transparently.
From the `deploy` folder, copy `.env.example` to `.env` and fill it in, then execute `docker compose -f docker-compose.example.yml up -d postgres`

#### Already existing Postgres installation

If you already have a Postgres database up and running, you need to execute these commands:

```sql
CREATE DATABASE conluz_db; 
CREATE DATABASE conluz_db_test;
CREATE USER luz WITH PASSWORD 'blank';
GRANT ALL PRIVILEGES ON DATABASE conluz_db TO luz;
GRANT ALL PRIVILEGES ON DATABASE conluz_db_test TO luz;
```
These commands will:
- Create two databases: `conluz_db` for running Conluz locally and `conluz_db_test` for integration tests. 
- Create a user called `luz` which will be used by Conluz.
- Grant privileges to the user `luz` over the databases `conluz_db` and `conluz_db_test`.

Then, you have to configure the database connection settings by defining the following environment variables:

```
SPRING_DATASOURCE_URL="jdbc:postgresql://postgres_ip:5432/conluz_db"
```

If you are running Postgres locally on `localhost:5432` you don't need to provide this environment variable because that is the default configuration.

4. Configure InfluxDB database

#### New InfluxDB installation

To have an InfluxDB database up and running in a few seconds, you can use the sanitized reference example `deploy/docker-compose.example.yml`. This file will do automatically all the configurations required transparently.
From the `deploy` folder, copy `.env.example` to `.env` and fill it in, then execute `docker compose -f docker-compose.example.yml up -d influxdb`

#### Already existing InfluxDB installation
If you already have an InfluxDB database up and running, you need to execute these commands:

```sql
CREATE DATABASE conluz_db
CREATE USER luz WITH PASSWORD 'blank'
GRANT ALL ON conluz_db TO luz
CREATE RETENTION POLICY one_month ON conluz_db DURATION 30d REPLICATION 1
CREATE RETENTION POLICY one_year ON conluz_db DURATION 365d REPLICATION 1
CREATE RETENTION POLICY forever ON conluz_db DURATION INF REPLICATION 1 DEFAULT
```
These commands will:
- Create a database called "conluz_db".
- Create a user called "luz".
- Grant privileges to the user "luz" over the database "conluz_db".
- Create a set of policies required by the app.

By default, the InfluxDB settings are:
```
url=http://localhost:8086
username=luz
password=blank
database=conluz_db
```

If you have your InfluxDB running with a different server, port, user credentials or database name, you would need to update the file `src/main/resources/application.properties` with your values.  

5. Run the application
   
   > **Important:**
   > 
   > Remember to apply all the configuration steps described above before start using the app.

    ```bash
   ./gradlew bootRun
    ```

    The application will be accessible at https://localhost:8443.

### Local development

Day-to-day local development needs only this repository: the example compose in `deploy/` starts
an empty PostgreSQL and InfluxDB, and the `local` Spring profile connects to them.

1. Create `deploy/.env` from the example, without overwriting one you already have:

   ```bash
   cp -n deploy/.env.example deploy/.env
   ```

   If `deploy/.env` already exists, edit it instead and check the values below. Set the
   credentials the `local` profile (`src/main/resources/application-local.properties`) expects:
   `luzgres`/`blank` for PostgreSQL and `luz`/`blank` for InfluxDB, on the database `conluz_db`
   that the init scripts create. This is a fixed, non-secret local dev convention, not a
   credential to protect (see [Already existing InfluxDB
   installation](#already-existing-influxdb-installation) above for the same convention).

   ```bash
   POSTGRES_USER=luzgres
   POSTGRES_PASSWORD=blank
   INFLUXDB_ADMIN_USER=admin
   INFLUXDB_ADMIN_PASSWORD=blank
   INFLUXDB_CONLUZ_USER=luz
   INFLUXDB_CONLUZ_USER_PASSWORD=blank
   ```

2. Start only the two databases:

   ```bash
   docker compose -f deploy/docker-compose.example.yml up -d postgres influxdb
   ```

3. Point the profile at them:

   ```bash
   export SPRING_DATASOURCE_URL=jdbc:postgresql://localhost:5432/conluz_db
   export SPRING_INFLUXDB_URL=http://localhost:8086
   ```

   Without these variables, the profile connects to `localhost:5433` (PostgreSQL) and
   `localhost:8087` (InfluxDB).

4. Run the application:

   ```bash
   make help   # list the available commands
   make run    # ./gradlew bootRun --args='--spring.profiles.active=local'
   make debug  # same, waiting for a debugger to attach on port 5005
   ```

   Both targets activate the `local` profile. The databases start empty.

To configure anything the profile leaves unset, such as email or the operator contact, pass an env
file: `make run ENV_FILE=deploy/.env`. Every variable in it is exported, and overrides the profile
wherever both set the same property — including `SPRING_DATASOURCE_URL`, `SPRING_INFLUXDB_*` and
`CONLUZ_JWT_SECRET_KEY`, so they must point at your local services. Quote values that contain spaces.
Without `ENV_FILE`, nothing is loaded.

> **Note:**
>
> The JWT secret in `application-local.properties` is only used if the `CONLUZ_JWT_SECRET_KEY`
> environment variable is **not** already set in your shell — that variable always takes
> precedence over the profile's value. If you've previously exported a real secret (e.g. copied
> from a production `.env`), `unset CONLUZ_JWT_SECRET_KEY` before running locally.


## Usage

### Initialize configuration

#### Default admin user

To be able to start using Conluz you must configure a user with administrative privileges.

This admin user will serve as the starting point for configuring additional users and the rest of the features related to the energy community.

The information that is required to provide to set up this admin user is:
- personal id
- password
- fullName
- email
- address

To be able to create that user you can use the `POST /api/v1/init` endpoint that does not require authentication providing a body like this:

```json
   {
      "defaultAdminUser":
      {
         "personalId": "01234567Z",
         "password": "a secure password!!",
         "fullName": "Energy Community Acme",
         "email": "adminemail@email.com",
         "address": "Fake Street 123 66633 Teruel (Spain)"
      }
   }
```

> **Important:**
>
> Once you initialize the default admin user for the first time, you will be unable to call this endpoint again. 
> 
> Instead, you should use the provided endpoints that require authentication.

### User Authentication

   When a user logs in or requests access to Conluz API, the authentication server generates a JWT token after verifying the user's credentials.

   The token contains information about the user (such as user ID, role, and expiration time) and is signed with a secret key known only to the authentication server.

   Example token payload:
   ```json
    {
         "sub": "92bd8615-f472-4331-8c90-8276cfb9441d",
         "iat": 1702663671,
         "exp": 1702665471,
         "role": "PARTNER"
    }
   ```

**Token Issuance**

   To get a valid token, firstly, a user must be configured in the application.
   
   Once the user is configured in the application, then you can use the `POST /api/v1/login` endpoint providing a body like this:
   ```json
    {
      "username": "01234567Z",
      "password": "a secure password!!"
    }
   ```

   If the login is successful, the server issues the JWT token to the client, which securely stores the token.

   Example login endpoint response:

   ```json
   {"token":"eyJhbGciOiJIUzI1NiJ9.eyJzdWIiOiIwMTIzNDU2N1oiLCJpYXQiOjE3MDMyODA2MTksImV4cCI6MTcwMzI4MjQxOX0.mNS-1EiY8tYDcVvrU_oR6Rlj9bpB3QNcSpqdP_7KH_o"}
   ```

**Token usage**

   The client includes the JWT token in the _Authorization_ header of subsequent API requests.

   ```
   GET /api/v1/users
   Authorization: Bearer eyJhbGciOiJIUzI1NiIsInR5cCI6IkpXVCJ9.eyJ1c2VyX2lkIjoiMTIzNDU2IiwidXNlcm5hbWUiOiJleGFtcGxlX3VzZXIiLCJyb2xlIjoiYWRtaW4iLCJleHAiOjE2NzI1MzExOTl9.TI6nlzA1J7WV2rZq2ZC1U4FiG7YXYp3JO0_TPKKmWNE
   ```

**Token Verification**

   The Conluz API server receives the request and verifies the JWT signature using a secret key.

   If the signature is valid, the server extracts and decodes the information from the token to identify the user and determine their access rights.

   If the token is expired or the signature is invalid, the server denies access.

> JWT authentication provides a stateless and secure way to authenticate and authorize users in the Conluz application without the need for sessions or storing user information on the server.

### API docs

Conluz provides API documentation in OpenAPI format, allowing anyone to understand and interact with the available endpoints. 

> **Important!**
> 
> To be able to access the documentation, first of all, you have to **run the app**.

You can access the documentation using two methods:

### 1. Download OpenAPI Specification

You can download the OpenAPI specification in either YAML or JSON format to view the detailed documentation. Follow the steps below:

- Navigate to the [API Documentation](https://localhost:8443/api-docs) section.

Then you can download and inspect the specification using your preferred tool.

### 2. Swagger UI

Alternatively, you can access the API documentation through the Swagger UI, a user-friendly graphical interface. Follow these steps:

- Navigate to the [Swagger UI](https://localhost:8443/api-docs/swagger-ui/index.html) link.
- Explore and interact with the API endpoints in a visually appealing and intuitive way.
- Swagger UI provides an easy way to understand request and response formats, and even allows you to make sample requests directly from the documentation.

## Deployment

> **Important!**
>
> Docker: Ensure that Docker is installed on your system. If not, you can download it from Docker's [official website](https://www.docker.com/get-started/).
> Docker Compose: This is a tool for defining and managing multi-container Docker applications. If you have Docker Desktop on your machine, Docker Compose should be pre-installed. If not, you can get it from [here](https://docs.docker.com/compose/install/).

### Deploy the app from the scratch

Here are the steps to deploy the app with the reference example in `deploy/` (see
[`deploy/README.md`](deploy/README.md) for every variable it reads):
1. Clone the repository
```shell
   git clone git@github.com:lucoenergia/conluz.git
   ```
2. Navigate to the deploy folder within the project directory
```shell
   cd conluz/deploy
   ```
3. Create `deploy/.env` from the example, without overwriting one you already have, and fill in your own values
```shell
   cp -n .env.example .env
   ```
If `.env` already exists, edit it instead and check the values against `.env.example`. At least set
`CONLUZ_JWT_SECRET_KEY` and the PostgreSQL and InfluxDB credentials. `.env` is gitignored and must never be committed.
4. Optionally, build your own image instead of using the published `ghcr.io/lucoenergia/conluz` one. From the project
root, build the jar, then the image:
```shell
   cd ..
   ./gradlew bootJar
   docker build -t conluz:1.0 -f Dockerfile .
   cd deploy
   ```
This builds the Docker image from the Dockerfile, which copies the jar from `build/libs`, and tags it `conluz:1.0`.
Replace the version number by the one you want to deploy, and set `CONLUZ_IMAGE=conluz:1.0` in `.env` so that the
compose file uses it. Here's what's happening in the command:
- `-t conluz:1.0` names (or "tags") the image.
- `-f Dockerfile` tells Docker where to find your Dockerfile.
- `.` tells Docker to use the current directory as the context for the build (i.e., sets the "build context").
To confirm if the Docker image has been built successfully, you can list all available Docker images with the command:
```shell
docker images
```
You should see the image (conluz:1.0) in the resulting list.
5. Start the services with Docker Compose
```shell
   docker compose -f docker-compose.example.yml up -d
   ```
This command starts all the services defined in `docker-compose.example.yml` in the background, in the correct
order. They run as the Compose project `conluz-example`.

At this point, the application should be running at https://localhost:8443.

To stop the application, you can run `docker compose -f docker-compose.example.yml stop conluz`.

To delete the application container, you can run `docker compose -f docker-compose.example.yml rm conluz`.

### Re-deploy a new version of the app

Run these commands from the `deploy` folder.

1. Choose the image of the new version

Either set `CONLUZ_IMAGE` in `.env` to the published tag you want, or build a new image from the project root with a
new version tag, something like:
 ```shell
./gradlew bootJar
docker build -t conluz:2.0 -f Dockerfile .
```
and set `CONLUZ_IMAGE=conluz:2.0` in `.env`.

2. Recreate the application container with the new image

```shell
docker compose -f docker-compose.example.yml pull conluz   # only for a published image
docker compose -f docker-compose.example.yml up -d conluz
```
Compose stops and removes the container of the previous version and starts one from the new image. The databases
keep running.

## Contributing

Pull requests are welcome. For major changes, please open an issue first
to discuss what you would like to change.

Please make sure to update tests as appropriate.

## License

This project is licensed under the [GNU Affero General Public License v3.0](LICENSE) (AGPL-3.0).

## Contact

For inquiries, please contact Luco Energía at [lucoenergia@gmail.com]().
