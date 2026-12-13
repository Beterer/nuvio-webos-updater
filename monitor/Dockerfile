FROM python:3.13-slim-bookworm@sha256:f0fa218d5b06f9b9235024fa061cde2cb141f726de52134471053d2d9b5324a3
WORKDIR /app
RUN command -v dpkg-deb && mkdir /state && chown 10001:10001 /state
COPY tools/check-release.py monitor/watch_release.py ./
USER 10001:10001
CMD ["python", "-I", "/app/watch_release.py"]
