# Builds the central server image: the same REST API the desktop and phone use,
# plus the website. No JavaFX is started, so this runs headless on a free host.

FROM maven:3.10-eclipse-temurin-25 AS build
WORKDIR /build

# Copy the POM first so dependency downloads are cached between builds.
COPY pom.xml .
RUN mvn -B -q dependency:go-offline

COPY src ./src
RUN mvn -B -q -DskipTests package

FROM eclipse-temurin:25-jre
WORKDIR /app

COPY --from=build /build/target/warehouse-management-*.jar ./warehouse-server.jar
COPY --from=build /build/target/app-libs/libs ./libs

# Render and most hosts hand the port over in $PORT; ServerMain reads it.
ENV PORT=8085
EXPOSE 8085

# Run as a non-root user.
RUN useradd --system --create-home warehouse
USER warehouse

CMD ["sh", "-c", "java -cp warehouse-server.jar:libs/* ServerMain"]
