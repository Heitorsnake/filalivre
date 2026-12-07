FROM postgres:18-bookworm
RUN apt-get update && apt-get install -y --no-install-recommends python3 ca-certificates && rm -rf /var/lib/apt/lists/*
COPY backend/certs/supabase-ca.crt /opt/supabase-ca.crt
COPY ops/transferencia/copiar.py /opt/copiar.py
USER postgres
ENTRYPOINT ["python3", "-u", "/opt/copiar.py"]
