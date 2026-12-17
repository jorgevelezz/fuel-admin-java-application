# ---- Compilación ----
FROM maven:3.9-eclipse-temurin-17 AS build
WORKDIR /app
COPY pom.xml .
RUN mvn -q -B dependency:go-offline
COPY src ./src
RUN mvn -q -B package -DskipTests

# ---- Ejecución ----
FROM eclipse-temurin:17-jre-alpine
WORKDIR /app
RUN addgroup -S fuel && adduser -S fuel -G fuel
COPY --from=build /app/target/*.jar app.jar
USER fuel
# Plan gratis de Render (512 MB y 0,1 CPU): heap pequeño y Serial GC, igual que fuel-api.
ENV JAVA_OPTS="-Xms48m -Xmx192m -Xss512k -XX:MaxMetaspaceSize=128m -XX:ReservedCodeCacheSize=40m -XX:MaxDirectMemorySize=32m -XX:+UseSerialGC -XX:TieredStopAtLevel=1 -XX:+ExitOnOutOfMemoryError"
EXPOSE 8100
ENTRYPOINT ["sh", "-c", "exec java $JAVA_OPTS -jar app.jar"]
