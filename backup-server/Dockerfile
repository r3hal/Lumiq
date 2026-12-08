FROM python:3.12-slim
WORKDIR /app
COPY requirements.txt ./
RUN pip install --no-cache-dir -r requirements.txt && useradd --system --uid 10001 lumiq
COPY lumiq_backup ./lumiq_backup
RUN mkdir /data && chown lumiq:lumiq /data
USER lumiq
ENV FOCAL_DATA=/data
EXPOSE 8000
CMD ["uvicorn", "lumiq_backup.app:app_factory", "--factory", "--host", "0.0.0.0", "--port", "8000", "--workers", "1", "--proxy-headers", "--forwarded-allow-ips", "*", "--no-access-log", "--log-level", "error"]
