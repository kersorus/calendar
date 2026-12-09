"""Transfer a 1.0 debug install across the one-time signing-key change using adb."""
import argparse
from contextlib import closing
import hashlib
import io
import os
from pathlib import Path
import re
import sqlite3
import subprocess
import sys
import tarfile
import tempfile


PACKAGE = "com.kersorus.reminder"
DB = "reminders.db"


def adb(*args, data=None):
    return subprocess.run([os.environ.get("ADB", "adb"), *args], input=data,
                          stdout=subprocess.PIPE, check=True).stdout


def app_shell(command, data=None):
    return adb("shell", "-T", f"run-as {PACKAGE} sh -c '{command}'", data=data)


def launch():
    adb("shell", "am", "start", "-W", "-n", PACKAGE + "/.CalendarActivity")


def snapshot(directory):
    if app_shell(f"if test -f databases/{DB}; then echo present; fi").strip() != b"present":
        return None
    files = adb("exec-out", "run-as", PACKAGE, "tar", "-cf", "-", "-C", "databases", ".")
    with tarfile.open(fileobj=io.BytesIO(files)) as archive:
        for item in archive:
            name = item.name.removeprefix("./")
            if item.isfile() and name in (DB, DB + "-wal", DB + "-journal"):
                (directory / name).write_bytes(archive.extractfile(item).read())
    return directory / DB


def inspect(db):
    if db.execute("PRAGMA integrity_check").fetchall() != [("ok",)] or db.execute("PRAGMA foreign_key_check").fetchone():
        raise ValueError("Копия базы не прошла проверку целостности.")
    db.execute("SELECT id,title,first_day,start_min,interval_days FROM events LIMIT 0")
    events = db.execute("SELECT count(*) FROM events").fetchone()[0]
    marks = db.execute("SELECT count(*) FROM progress WHERE done=1").fetchone()[0]
    return db.execute("PRAGMA user_version").fetchone()[0], events, marks


def backup(path, directory):
    source = snapshot(directory)
    if not source or not source.is_file():
        raise ValueError("На устройстве пока нет базы напоминаний.")
    compact = directory / "backup.sqlite"
    with closing(sqlite3.connect(source)) as db, closing(sqlite3.connect(compact)) as copy:
        db.backup(copy)
        version, events, marks = inspect(copy)
        if version != 1:
            raise ValueError("Для переноса нужна база версии 1.0.")
    # Reserve the name exclusively so an earlier backup is never truncated.
    with os.fdopen(os.open(path, os.O_CREAT | os.O_EXCL | os.O_WRONLY, 0o600), "wb") as target:
        target.write(compact.read_bytes())
        target.flush()
        os.fsync(target.fileno())
    print(f"Копия сохранена: {path}. Событий — {events}, отметок выполнения — {marks}.")


def restore(path, directory):
    if not path.is_file():
        raise ValueError("Файл копии не найден.")
    with closing(sqlite3.connect(path.resolve().as_uri() + "?mode=ro", uri=True)) as source:
        version, events, marks = inspect(source)
        if version != 1:
            raise ValueError("Выберите копию версии 1.0.")
        # Produce a standalone database even if the input uses a write-ahead log.
        clean = directory / "restore.sqlite"
        with closing(sqlite3.connect(clean)) as copy:
            source.backup(copy)
    current = snapshot(directory)
    if current:
        with closing(sqlite3.connect(current)) as target:
            target_version, count, done = inspect(target)
            colors = target_version >= 2 and target.execute("SELECT 1 FROM palette LIMIT 1").fetchone()
            if count or done or colors:
                raise ValueError("В новом приложении уже есть данные. Перенос возможен в пустую установку.")
    data = clean.read_bytes()
    app_shell("mkdir -p databases && cat > databases/transfer.tmp", data=data)
    staged = adb("exec-out", "run-as", PACKAGE, "cat", "databases/transfer.tmp")
    if hashlib.sha256(staged).digest() != hashlib.sha256(data).digest():
        raise ValueError("Копия на телефоне не прошла проверку SHA-256.")
    app_shell(f"cd databases && rm -f {DB}-shm {DB}-wal {DB}-journal && mv transfer.tmp {DB}")
    print(f"Перенесено событий — {events}, отметок выполнения — {marks}.")


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("action", choices=("backup", "restore"))
    parser.add_argument("file", type=Path)
    args = parser.parse_args()
    info = adb("shell", "dumpsys", "package", PACKAGE).decode(errors="replace")
    version = re.search(r"\bversionCode=(\d+)", info)
    if not version or ((args.action == "backup") != (int(version[1]) == 1)):
        raise ValueError("Для backup установите версию 1.0, для restore — новую версию приложения.")
    adb("shell", "run-as", PACKAGE, "pwd")
    adb("shell", "am", "force-stop", PACKAGE)
    try:
        with tempfile.TemporaryDirectory() as temp:
            (backup if args.action == "backup" else restore)(args.file, Path(temp))
    finally:
        launch()


if __name__ == "__main__":
    try:
        main()
    except (OSError, sqlite3.Error, ValueError, tarfile.TarError, subprocess.CalledProcessError) as error:
        sys.exit(str(error))
