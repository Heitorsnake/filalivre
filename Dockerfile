FROM maven:3.9.11-eclipse-temurin-25 AS build

WORKDIR /build
COPY backend/pom.xml backend/pom.xml
COPY backend/src backend/src
RUN mvn -f backend/pom.xml clean package -DskipTests

FROM eclipse-temurin:25-jre

WORKDIR /app
COPY --from=build /build/backend/target/filalivre-backend-1.0.0.jar app.jar
COPY frontend /frontend
COPY backend/certs/supabase-ca.crt /app/supabase-ca.crt

ENV FILALIVRE_FRONTEND_PATH=/frontend
ENV FILALIVRE_DEMO_DATA=false


EXPOSE 8080
ENV TZ=America/Sao_Paulo
ENTRYPOINT ["java", "-Duser.timezone=America/Sao_Paulo", "-jar", "app.jar"]