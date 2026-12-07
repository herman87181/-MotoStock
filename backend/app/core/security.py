"""Hash de contraseñas, JWT de acceso y tokens de refresh."""

from __future__ import annotations

import hashlib
import secrets
from datetime import UTC, datetime, timedelta
from typing import Any

import jwt
from argon2 import PasswordHasher
from argon2.exceptions import VerificationError, VerifyMismatchError

from app.core.config import get_settings
from app.core.errors import ErrorMotoStock

_hasher = PasswordHasher(time_cost=3, memory_cost=65536, parallelism=4, hash_len=32, salt_len=16)


def hash_password(password: str) -> str:
    return _hasher.hash(password)


def verificar_password(hash_guardado: str, password: str) -> bool:
    try:
        return _hasher.verify(hash_guardado, password)
    except (VerifyMismatchError, VerificationError):
        return False


def generar_refresh_token() -> str:
    return secrets.token_urlsafe(48)


def hash_token(token: str) -> str:
    return hashlib.sha256(token.encode("utf-8")).hexdigest()


def crear_access_token(
    *, usuario_id: str, sesion_id: str, dispositivo_id: str
) -> tuple[str, datetime]:
    settings = get_settings()
    ahora = datetime.now(UTC)
    expira = ahora + timedelta(minutes=settings.access_token_minutos)
    payload: dict[str, Any] = {
        "sub": usuario_id,
        "sid": sesion_id,
        "did": dispositivo_id,
        "iss": settings.jwt_issuer,
        "aud": settings.jwt_audience,
        "iat": int(ahora.timestamp()),
        "exp": int(expira.timestamp()),
        "jti": str(secrets.token_hex(16)),
    }
    token = jwt.encode(payload, settings.jwt_signing_key, algorithm="HS256")
    return token, expira


def decodificar_access_token(token: str) -> dict[str, Any]:
    settings = get_settings()
    try:
        return jwt.decode(
            token,
            settings.jwt_signing_key,
            algorithms=["HS256"],
            issuer=settings.jwt_issuer,
            audience=settings.jwt_audience,
            options={"require": ["exp", "iat", "sub", "sid", "did"]},
        )
    except jwt.ExpiredSignatureError as exc:
        raise ErrorMotoStock("SESION_EXPIRADA", "La sesión expiró.", status_code=401) from exc
    except jwt.PyJWTError as exc:
        raise ErrorMotoStock("TOKEN_INVALIDO", "Token inválido.", status_code=401) from exc
