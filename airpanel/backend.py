"""AirPanel operations for a single authenticated Cockpit request (Linux)."""
import contextlib
import ctypes
import errno
import fcntl
import functools
import grp
import os
import pwd
import re
import shutil
import stat
import tempfile


_LIMIT = 4 * 1024 * 1024
_VIRTUAL = {"proc", "dev", "sys"}
_ROOTS = {"/", "/boot", "/bin", "/etc", "/home", "/usr", "/var", "/opt",
          "/root", "/srv", "/mnt", "/media", "/lib", "/lib64", "/run",
          "/sbin", "/tmp", "/lost+found", "/snap", "/var/lib", "/usr/local",
          "/home/demo"}
_CHANGED = "Объект изменился. Обновите список или откройте файл заново."
_REGULAR = "Выберите обычный файл. Для ссылки сначала откройте её цель."
_DIRFLAGS = os.O_PATH | os.O_DIRECTORY | os.O_NOFOLLOW


def _guard(path, write):
    parts = path.split("/")
    if any(p.startswith(".airpanel-trash-") for p in parts):
        raise ValueError("Для этой папки используйте раздел «Корзина».")
    if write and (path == "/" or parts[1] in _VIRTUAL):
        raise ValueError("Для этого системного пути доступен только просмотр списка.")
    return path


def checked(path, write=False):
    """Canonicalize ancestors, but act on a final symlink itself."""
    if not isinstance(path, str) or not path.startswith("/") or "\0" in path:
        raise ValueError("Укажите полный путь от /.")
    path = "/" + path.strip("/")
    _guard(path, write)
    if path == "/":
        return path
    parent, leaf = os.path.split(path)
    if leaf in (".", ".."):
        raise ValueError("Укажите имя файла или папки.")
    return _guard(os.path.join(os.path.realpath(parent, strict=True), leaf), write)


def _mounts():
    with open("/proc/self/mountinfo", encoding="utf-8", errors="surrogateescape") as stream:
        for line in stream:
            yield re.sub(r"\\([0-7]{3})", lambda m: chr(int(m[1], 8)), line.split()[4])


def movable(path):
    path = checked(path, True)
    if path in _ROOTS or any(m == path or m.startswith(path + "/") for m in _mounts()):
        raise ValueError("Системный каталог или точку монтирования нельзя переместить.")
    mode = os.lstat(path).st_mode
    if not (stat.S_ISDIR(mode) or stat.S_ISREG(mode) or stat.S_ISLNK(mode)):
        raise ValueError("Нельзя перемещать устройство, сокет или канал.")
    return path


@contextlib.contextmanager
def _directory(path):
    # Reopen the canonical path one component at a time without following new links.
    fd = os.open("/", _DIRFLAGS)
    try:
        for part in path.split("/"):
            if part:
                nxt = os.open(part, _DIRFLAGS, dir_fd=fd)
                os.close(fd)
                fd = nxt
        yield fd
    finally:
        os.close(fd)


def _rename(srcdir, src, dstdir, dst):
    rename = ctypes.CDLL(None, use_errno=True).renameat2
    result = rename(srcdir, os.fsencode(src), dstdir, os.fsencode(dst), 1)  # RENAME_NOREPLACE
    if result:
        code = ctypes.get_errno()
        raise OSError(code, os.strerror(code), dst)


def rename_noreplace(src, dest):
    """Internal, also used with trusted trash paths. Paths must already be checked."""
    with _directory(os.path.dirname(src)) as a, _directory(os.path.dirname(dest)) as b:
        _rename(a, os.path.basename(src), b, os.path.basename(dest))


@functools.lru_cache(maxsize=1024)
def _owner(uid, gid):
    try:
        user = pwd.getpwuid(uid).pw_name
    except KeyError:
        user = str(uid)
    try:
        group = grp.getgrgid(gid).gr_name
    except KeyError:
        group = str(gid)
    return user + ":" + group


def _version(s):
    return f"{s.st_dev}:{s.st_ino}:{s.st_size}:{s.st_mtime_ns}:{s.st_ctime_ns}"


def _verify(s, version):
    if version is not None and _version(s) != version:
        raise ValueError(_CHANGED)


def info(path):
    s = os.lstat(path)
    m = s.st_mode
    kind = ("dir" if stat.S_ISDIR(m) else "file" if stat.S_ISREG(m)
            else "link" if stat.S_ISLNK(m) else "other")
    item = dict(name=os.path.basename(path) or "/", type=kind, size=s.st_size,
                mtime=s.st_mtime, mode=f"{stat.S_IMODE(m):04o}",
                owner=_owner(s.st_uid, s.st_gid), version=_version(s))
    if kind == "link":
        item.update(target=None, resolved=None, dir=False)
        with contextlib.suppress(OSError):
            item["target"] = os.readlink(path)
            item["resolved"] = os.path.realpath(path, strict=True)
            item["dir"] = os.path.isdir(item["resolved"])
    return item


def _listing(path):
    path = _guard(os.path.realpath(path, strict=True), False)
    items = []
    skipped = 0
    with os.scandir(path) as entries:
        for entry in entries:
            if entry.name.startswith(".airpanel-trash-"):
                continue
            try:
                items.append(info(entry.path))
            except FileNotFoundError:
                pass  # e.g. a process exited in /proc
            except OSError:
                skipped += 1
                items.append(dict(name=entry.name, type="other", size=None, mtime=None,
                                  mode="—", owner="—", version=None))
    return dict(path=path, items=items, skipped=skipped)


@contextlib.contextmanager
def _reader(parent, name, version=None):
    s = os.stat(name, dir_fd=parent, follow_symlinks=False)
    if not stat.S_ISREG(s.st_mode):
        raise ValueError(_REGULAR)
    _verify(s, version)
    fd = os.open(name, os.O_RDONLY | os.O_NONBLOCK | os.O_NOFOLLOW, dir_fd=parent)
    with os.fdopen(fd, "rb") as stream:
        _verify(os.fstat(fd), _version(s))
        yield stream, s


def _read(parent, name, version):
    with _reader(parent, name, version) as (stream, s):
        data = stream.read(_LIMIT + 1)
        if len(data) > _LIMIT:
            raise ValueError("Для редактора нужен файл до 4 МиБ. Скачайте его для работы на компьютере.")
        if b"\0" in data:
            raise ValueError("Двоичный файл нельзя открыть в текстовом редакторе.")
        try:
            text = data.decode("utf-8")
        except UnicodeDecodeError:
            raise ValueError("Редактор поддерживает только текст UTF-8.") from None
        _verify(os.fstat(stream.fileno()), _version(s))
        return dict(text=text, version=_version(s))


def _metadata(src, dst, s, copying=False):
    # Do not silently drop ownership, mode, POSIX ACLs or extended attributes.
    new = os.fstat(dst)
    if copying and os.geteuid() and (new.st_uid, new.st_gid) != (s.st_uid, s.st_gid):
        # A non-admin may copy readable files, but may not assign another owner.
        # Keep the new identity and never transplant elevated executable bits.
        os.fchmod(dst, s.st_mode & 0o777)
        return
    if (new.st_uid, new.st_gid) != (s.st_uid, s.st_gid):
        os.fchown(dst, s.st_uid, s.st_gid)
    os.fchmod(dst, stat.S_IMODE(s.st_mode))
    attrs = set(os.listxattr(src))
    current = set(os.listxattr(dst))
    for key in current - attrs:
        if key.startswith("system.posix_acl_"):
            os.removexattr(dst, key)
    for key in attrs:
        value = os.getxattr(src, key)
        if key not in current or os.getxattr(dst, key) != value:
            os.setxattr(dst, key, value)
    if stat.S_IMODE(os.fstat(dst).st_mode) != stat.S_IMODE(s.st_mode):
        raise ValueError("Не удалось сохранить права доступа.")


@contextlib.contextmanager
def _stage(parent):
    # Stage on the destination filesystem. No partial data is published.
    with tempfile.TemporaryDirectory(dir=f"/proc/self/fd/{parent}", prefix=".airpanel-work-") as tmp:
        with _directory_from_parent(parent, os.path.basename(tmp)) as fd:
            yield fd


@contextlib.contextmanager
def _directory_from_parent(parent, name):
    fd = os.open(name, os.O_RDONLY | os.O_DIRECTORY | os.O_NOFOLLOW, dir_fd=parent)
    try:
        yield fd
    finally:
        os.close(fd)


def _write(parent, name, text, version, replace):
    if not isinstance(text, str) or "\0" in text:
        raise ValueError("Введите текст без нулевых символов.")
    data = text.encode("utf-8")
    if len(data) > _LIMIT:
        raise ValueError("Редактор поддерживает файлы до 4 МиБ.")
    with contextlib.ExitStack() as stack:
        if replace:
            if not version:
                raise ValueError("Сначала откройте текущую версию файла.")
            stream, s = stack.enter_context(_reader(parent, name, version))
            fd = stream.fileno()
            fcntl.flock(fd, fcntl.LOCK_EX | fcntl.LOCK_NB)
            if s.st_nlink > 1:
                raise ValueError("У файла несколько жёстких ссылок. Сохраните изменения отдельно.")
            if not os.access(name, os.W_OK, dir_fd=parent, effective_ids=True):
                raise PermissionError(errno.EACCES, os.strerror(errno.EACCES), name)
        stage = stack.enter_context(_stage(parent))
        out = os.open("item", os.O_WRONLY | os.O_CREAT | os.O_EXCL, 0o644, dir_fd=stage)
        with os.fdopen(out, "wb") as target:
            target.write(data)
            target.flush()
            if replace:
                _metadata(fd, out, s)
            os.fsync(out)
        if replace:
            _verify(os.stat(name, dir_fd=parent, follow_symlinks=False), version)
            os.replace("item", name, src_dir_fd=stage, dst_dir_fd=parent)
        else:
            _rename(stage, "item", parent, name)


def _copy(srcdir, name, dstdir, dst, path, mounts, version=None):
    s = os.stat(name, dir_fd=srcdir, follow_symlinks=False)
    _verify(s, version)
    if path in mounts:
        raise ValueError("Нельзя копировать целую точку монтирования. Выберите её содержимое.")
    if stat.S_ISLNK(s.st_mode):
        os.symlink(os.readlink(name, dir_fd=srcdir), dst, dir_fd=dstdir)
    elif stat.S_ISREG(s.st_mode):
        with _reader(srcdir, name, _version(s)) as (stream, _):
            out = os.open(dst, os.O_WRONLY | os.O_CREAT | os.O_EXCL, 0o600, dir_fd=dstdir)
            with os.fdopen(out, "wb") as target:
                shutil.copyfileobj(stream, target, 1024 * 1024)
                target.flush()
                _metadata(stream.fileno(), out, s, copying=True)
    elif stat.S_ISDIR(s.st_mode):
        os.mkdir(dst, 0o700, dir_fd=dstdir)
        with _directory_from_parent(srcdir, name) as a, _directory_from_parent(dstdir, dst) as b:
            _verify(os.fstat(a), _version(s))
            for entry in os.listdir(a):
                if not entry.startswith(".airpanel-trash-"):
                    _copy(a, entry, b, entry, os.path.join(path, entry), mounts)
            _metadata(a, b, s, copying=True)
    else:
        raise ValueError("Не удалось скопировать устройство, сокет или канал.")
    _verify(os.stat(name, dir_fd=srcdir, follow_symlinks=False), _version(s))
    os.utime(dst, ns=(s.st_atime_ns, s.st_mtime_ns), dir_fd=dstdir, follow_symlinks=False)


def _transfer(op, path, dest, version):
    dest = checked(dest, True)
    if dest == path or dest.startswith(path + "/"):
        raise ValueError("Выберите другое место вне исходной папки.")
    if op == "move":
        movable(path)
        _verify(os.lstat(path), version)
        try:
            rename_noreplace(path, dest)
        except OSError as exc:
            if exc.errno == errno.EXDEV:
                raise ValueError("Для переноса на другой диск сначала скопируйте объект.") from None
            raise
    else:
        with _directory(os.path.dirname(path)) as a, _directory(os.path.dirname(dest)) as b:
            name = os.path.basename(dest)
            try:
                os.stat(name, dir_fd=b, follow_symlinks=False)
            except FileNotFoundError:
                pass
            else:
                raise FileExistsError(errno.EEXIST, os.strerror(errno.EEXIST), dest)
            with _stage(b) as tmp:
                _copy(a, os.path.basename(path), tmp, "item", path, set(_mounts()), version)
                _rename(tmp, "item", b, name)
    return info(dest)


def _permissions(q, parent, name):
    fd = os.open(name, os.O_PATH | os.O_NOFOLLOW, dir_fd=parent)
    try:
        s = os.fstat(fd)
        _verify(s, q.get("version"))
        if not (stat.S_ISREG(s.st_mode) or stat.S_ISDIR(s.st_mode)):
            raise ValueError("Для изменения прав выберите обычный файл или папку.")
        pinned = f"/proc/self/fd/{fd}"
        if q["op"] == "chmod":
            mode = q.get("mode")
            if not isinstance(mode, str) or not re.fullmatch("[0-7]{3,4}", mode):
                raise ValueError("Укажите права тремя или четырьмя цифрами от 0 до 7.")
            os.chmod(pinned, int(mode, 8))
        else:
            owner = q.get("owner")
            if not isinstance(owner, str) or owner.count(":") != 1:
                raise ValueError("Укажите владельца в формате пользователь:группа.")
            user, group = owner.split(":")
            try:
                uid = int(user) if user.isdecimal() else pwd.getpwnam(user).pw_uid
                gid = int(group) if group.isdecimal() else grp.getgrnam(group).gr_gid
                os.chown(pinned, uid, gid)
            except (KeyError, OverflowError):
                raise ValueError("Проверьте имя пользователя и группу.") from None
    finally:
        os.close(fd)


def files(q):
    op, version = q.get("op"), q.get("version")
    path = checked(q.get("path"), op not in ("list", "stat"))
    if op == "list":
        return _listing(path)
    if op == "stat":
        return info(path)
    if op in ("copy", "move"):
        return _transfer(op, path, q.get("dest"), version)
    parent, name = os.path.split(path)
    with _directory(parent) as fd:
        if op == "read":
            return _read(fd, name, version)
        if op in ("save", "create"):
            _write(fd, name, q.get("text", "" if op == "create" else None), version, op == "save")
        elif op == "mkdir":
            os.mkdir(name, 0o755, dir_fd=fd)
        elif op == "link":
            target = q.get("target")
            if not isinstance(target, str) or not target or "\0" in target:
                raise ValueError("Укажите цель ссылки.")
            os.symlink(target, name, dir_fd=fd)
        elif op in ("chmod", "chown"):
            _permissions(q, fd, name)
        else:
            raise ValueError("Неизвестная операция с файлами.")
    return info(path)
