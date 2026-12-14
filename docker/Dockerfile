FROM registry.access.redhat.com/ubi9/openjdk-25

ENV LANGUAGE='en_US:en'

ARG SPRING_PROFILE=dev
ENV SPRING_PROFILES_ACTIVE=${SPRING_PROFILE}

# Match the base image's non-root application user.
COPY --chown=185 build/libs/*.jar /deployments/app.jar

# The API and, under /api/v1/actuator, health and Prometheus listen on PORT from the stack file
# (8080 when unset); the stack publishes that port, so this is documentation only
EXPOSE 8080

USER 185

ENV JAVA_APP_JAR="/deployments/app.jar"

# Use the shell to expand deployment-supplied JVM options.
ENTRYPOINT ["sh", "-c", "java $JAVA_OPTS -Dspring.profiles.active=$SPRING_PROFILES_ACTIVE -jar $JAVA_APP_JAR"]