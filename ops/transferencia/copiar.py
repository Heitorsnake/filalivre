"""Manutenção temporária. Só publica contagens e estado da transferência."""
import hashlib
import http.server
import os
import pathlib
import re
import subprocess
import tempfile
import threading
import time
import urllib.parse

REF = "ugeivkocebhkukfxzfyn"
SCHEMA = "filalivre"
ROLE = "filalivre_app"
EXPECTED = {"usuarios", "mercados", "caixas", "solicitacoes", "registros_acao", "flyway_schema_history"}

def command(args, env, **kwargs):
    # pg_restore pode incluir o conteúdo de uma linha inválida no diagnóstico.
    return subprocess.run(args, env=env, check=True, stderr=subprocess.PIPE, **kwargs)

def sql(env, query):
    return command(["psql", "-XAtq", "-v", "ON_ERROR_STOP=1", "-c", query], env,
                   stdout=subprocess.PIPE, text=True).stdout.strip()

def environment(**settings):
    return {**os.environ, "PGCONNECT_TIMEOUT": "8", **settings}

def source_connection():
    uri = urllib.parse.urlsplit(os.environ["SPRING_DATASOURCE_URL"].removeprefix("jdbc:"))
    if not uri.hostname or not uri.hostname.startswith("dpg-dc6nqinf3r2c73alrcug-a") or uri.path != "/filalivre_postgres":
        raise ValueError("Origem diferente do banco previsto")
    return environment(PGHOST=uri.hostname, PGPORT=str(uri.port or 5432), PGDATABASE=uri.path[1:],
                       PGUSER=os.environ["SPRING_DATASOURCE_USERNAME"],
                       PGPASSWORD=os.environ["SPRING_DATASOURCE_PASSWORD"])

def destination_connection():
    for host, username in [
        ("aws-0-us-east-1.pooler.supabase.com", ROLE + "." + REF),
        ("aws-1-us-east-1.pooler.supabase.com", ROLE + "." + REF),
        ("db." + REF + ".supabase.co", ROLE),
    ]:
        conn = environment(PGHOST=host, PGPORT="5432", PGDATABASE="postgres", PGUSER=username,
                           PGPASSWORD=os.environ["FILALIVRE_MIGRATION_PASSWORD"], PGSSLMODE="verify-full",
                           PGSSLROOTCERT="/opt/supabase-ca.crt")
        try:
            if sql(conn, "select current_user, has_schema_privilege(current_user, 'filalivre', 'CREATE')") == ROLE + "|t":
                print("DESTINO_VALIDADO", host, flush=True)
                return conn
        except subprocess.CalledProcessError as exc:
            print("DIAGNOSTICO_TLS", host, exc.stderr.splitlines()[0][:350], flush=True)
            continue
    raise RuntimeError("Não foi possível autenticar o destino com TLS")

class Maintenance(http.server.BaseHTTPRequestHandler):
    def do_GET(self):
        self.send_response(503)
        self.send_header("Content-Type", "text/plain; charset=utf-8")
        self.send_header("Retry-After", "120")
        self.end_headers()
        self.wfile.write("FilaLivre em manutenção. Tente novamente em alguns minutos.".encode())
    do_POST = do_GET
    def log_message(self, *args):
        pass

def tables(conn, schema):
    names = sql(conn, f"select tablename from pg_tables where schemaname='{schema}' order by 1").splitlines()
    if not EXPECTED.issubset(names) or not all(re.fullmatch(r"[a-z_][a-z0-9_]*", n) for n in names):
        raise RuntimeError("Estrutura de origem inesperada")
    return names

def fingerprint(conn, schema, table, workdir):
    relation = f'"{schema}"."{table}"'
    query = f'COPY (select to_jsonb(t)::text as linha from {relation} t order by (to_jsonb(t)::text) collate "C") TO STDOUT'
    with tempfile.TemporaryFile(dir=workdir) as f:
        command(["psql", "-Xq", "-v", "ON_ERROR_STOP=1", "-c", query], conn, stdout=f)
        f.seek(0)
        digest = hashlib.file_digest(f, "sha256").hexdigest()
    return sql(conn, "select count(*) from " + relation), digest

def sequences(conn, schema):
    names = sql(conn, f"select sequencename from pg_sequences where schemaname='{schema}' order by 1").splitlines()
    if not all(re.fullmatch(r"[a-z_][a-z0-9_]*", n) for n in names):
        raise RuntimeError("Sequência inesperada")
    return {n: sql(conn, f'select last_value, is_called from "{schema}"."{n}"') for n in names}

def copy(src, dst, names, root):
    stage = environment(PGHOST=str(root), PGPORT="5433", PGUSER="postgres", PGDATABASE="postgres")
    data = str(root / "pgdata")
    command(["/usr/lib/postgresql/18/bin/initdb", "-D", data, "-A", "trust", "--no-locale", "--encoding=UTF8"], stage, stdout=subprocess.DEVNULL)
    command(["/usr/lib/postgresql/18/bin/pg_ctl", "-D", data, "-l", str(root/"local.log"),
             "-o", f"-p 5433 -k {root} -c listen_addresses=''", "-w", "start"], stage, stdout=subprocess.DEVNULL)
    try:
        archive = str(root / "dados.dump")
        command(["pg_dump", "-Fc", "--schema=public", "--no-acl", "--no-comments", "--no-owner", "-f", archive], src)
        original = command(["pg_restore", "-l", archive], stage, stdout=subprocess.PIPE, text=True).stdout
        source_toc = root / "source.list"
        source_toc.write_text("\n".join(row for row in original.splitlines() if " SCHEMA - public " not in row) + "\n")
        command(["pg_restore", "--single-transaction", "--no-owner", "--no-acl", "-L", str(source_toc), "-d", "postgres", archive], stage)
        sql(stage, "alter schema public rename to filalivre")
        command(["pg_dump", "-Fc", "--schema=filalivre", "--no-acl", "--no-comments", "--no-owner", "-f", archive], stage)
        entries = command(["pg_restore", "-l", archive], stage, stdout=subprocess.PIPE, text=True).stdout
        toc = root / "restore.list"
        toc.write_text("\n".join(row for row in entries.splitlines() if " SCHEMA - filalivre " not in row) + "\n")
        if sql(dst, "select count(*) from pg_class where relnamespace='filalivre'::regnamespace") != "0":
            raise RuntimeError("Destino já contém objetos")
        command(["pg_restore", "--single-transaction", "--no-owner", "--no-acl", "-L", str(toc), "-d", "postgres", archive], dst)
        if tables(dst, SCHEMA) != names: raise RuntimeError("Tabelas divergentes")
        for table in names:
            before = fingerprint(src, "public", table, root)
            after = fingerprint(dst, SCHEMA, table, root)
            if before != after: raise RuntimeError("Dados divergentes: " + table)
            print("TABELA_VALIDADA", table, before[0])
        if sequences(src, "public") != sequences(dst, SCHEMA): raise RuntimeError("Sequências divergentes")
    finally:
        command(["/usr/lib/postgresql/18/bin/pg_ctl", "-D", data, "-m", "immediate", "stop"], stage, stdout=subprocess.DEVNULL)

src = source_connection()
names = tables(src, "public")
dst = destination_connection()
server = http.server.ThreadingHTTPServer(("0.0.0.0", int(os.environ.get("PORT", "10000"))), Maintenance)
threading.Thread(target=server.serve_forever, daemon=True).start()
print("MANUTENCAO_PRONTA")
while sql(dst, "select coalesce(obj_description('filalivre'::regnamespace, 'pg_namespace'),'')") != "copiar_20261207":
    time.sleep(5)
try:
    with tempfile.TemporaryDirectory(prefix="filalivre-") as folder:
        copy(src, dst, names, pathlib.Path(folder))
    print("MIGRACAO_VALIDADA")
except Exception as error:
    print("MIGRACAO_FALHOU", type(error).__name__)
    if isinstance(error, subprocess.CalledProcessError):
        for line in error.stderr.decode(errors="replace").splitlines():
            if 'ERROR:' in line or 'FATAL:' in line: print(line.split('DETAIL:')[0][:220]); break
while True: time.sleep(60)
