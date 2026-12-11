# Builds clipup into a small container for hosts like Render.
# ---- build ----
FROM eclipse-temurin:21-jdk AS build
ARG SBT_VERSION=1.11.7
RUN apt-get update && apt-get install -y --no-install-recommends curl ca-certificates && rm -rf /var/lib/apt/lists/* \
 && curl -fsSL "https://github.com/sbt/sbt/releases/download/v${SBT_VERSION}/sbt-${SBT_VERSION}.tgz" | tar xz -C /opt
ENV PATH="/opt/sbt/bin:${PATH}"
WORKDIR /app
# Download dependencies first so later builds are faster
COPY project ./project
COPY build.sbt ./
RUN sbt -batch update
COPY . .
RUN sbt -batch stage

# ---- run ----
FROM eclipse-temurin:21-jre
WORKDIR /app
COPY --from=build /app/target/universal/stage /app
# Small memory footprint for free hosting plans
ENV JAVA_OPTS="-Xmx300m -XX:+UseSerialGC"
EXPOSE 9000
CMD ["sh", "-c", "exec /app/bin/clipup -Dhttp.port=${PORT:-9000} -Dpidfile.path=/dev/null"]
