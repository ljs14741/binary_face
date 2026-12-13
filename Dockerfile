# 자바 17 기본 이미지
FROM eclipse-temurin:17-jdk-jammy

WORKDIR /app

# Jenkins 가 gradle 로 만든 war 를 넣음
COPY build/libs/face-0.0.1-SNAPSHOT.war /app/face.war

ENV TZ=Asia/Seoul

CMD ["java", "-jar", "-Duser.timezone=Asia/Seoul", "/app/face.war"]
