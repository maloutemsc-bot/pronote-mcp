"""Serveur MCP Pronote (ENT Val-de-Marne) pour Claude.

Variables d'environnement :
  PRONOTE_USERNAME  identifiant ENT (obligatoire)
  PRONOTE_PASSWORD  mot de passe ENT (obligatoire)
  MCP_SECRET        chaîne secrète qui protège l'URL du connecteur (obligatoire)
  PRONOTE_URL       URL Pronote élève, ex. https://XXXXXXXX.index-education.net/pronote/eleve.html (obligatoire)
  PRONOTE_ENT       nom de la fonction ENT de pronotepy (défaut : ent_94)
  PORT              port HTTP (fourni par l'hébergeur)
"""

from __future__ import annotations

import datetime as dt
import hmac
import html
import os
import threading
from typing import Any, Callable, Optional

import uvicorn
from mcp.server.mcpserver import MCPServer
from mcp.server.transport_security import TransportSecuritySettings
from starlette.requests import Request
from starlette.responses import HTMLResponse

PRONOTE_URL = os.environ.get("PRONOTE_URL", "")
ENT_NAME = os.environ.get("PRONOTE_ENT", "ent_94")
USERNAME = os.environ.get("PRONOTE_USERNAME", "")
PASSWORD = os.environ.get("PRONOTE_PASSWORD", "")
SECRET = os.environ.get("MCP_SECRET", "")

if len(SECRET) < 16:
    raise SystemExit("MCP_SECRET doit faire au moins 16 caractères.")

# ---------------------------------------------------------------------------
# Connexion Pronote (une seule session, recréée si elle expire)
# ---------------------------------------------------------------------------

_lock = threading.Lock()
_client: Any = None


def _login() -> Any:
    import pronotepy
    from pronotepy import ent as ent_module

    if not PRONOTE_URL:
        raise RuntimeError("PRONOTE_URL n'est pas configurée.")
    if not USERNAME or not PASSWORD:
        raise RuntimeError("PRONOTE_USERNAME / PRONOTE_PASSWORD ne sont pas configurés.")
    ent_func = getattr(ent_module, ENT_NAME, None) if ENT_NAME else None
    client = pronotepy.Client(PRONOTE_URL, username=USERNAME, password=PASSWORD, ent=ent_func)
    if not client.logged_in:
        raise RuntimeError("Connexion à Pronote refusée (identifiants ENT ?).")
    return client


def with_client(fn: Callable[[Any], Any]) -> Any:
    """Exécute fn(client) ; reconnecte une fois si la session a expiré."""
    global _client
    with _lock:
        for attempt in (1, 2):
            try:
                if _client is None:
                    _client = _login()
                return fn(_client)
            except Exception:
                _client = None
                if attempt == 2:
                    raise


# ---------------------------------------------------------------------------
# Utilitaires
# ---------------------------------------------------------------------------


def parse_date(value: Optional[str], default: dt.date) -> dt.date:
    if not value:
        return default
    value = value.strip()
    for fmt in ("%Y-%m-%d", "%d/%m/%Y", "%d/%m/%y"):
        try:
            return dt.datetime.strptime(value, fmt).date()
        except ValueError:
            pass
    raise ValueError(f"Date invalide : {value!r} (format attendu AAAA-MM-JJ)")


def norm(s: Optional[str]) -> str:
    import unicodedata

    s = unicodedata.normalize("NFKD", s or "").encode("ascii", "ignore").decode()
    return s.lower().strip()


def subject_matches(name: Optional[str], wanted: Optional[str]) -> bool:
    return not wanted or norm(wanted) in norm(name)


def pick_period(client: Any, name: Optional[str]) -> Any:
    if not name:
        return client.current_period
    for p in client.periods:
        if norm(name) in norm(p.name):
            return p
    names = ", ".join(p.name for p in client.periods)
    raise ValueError(f"Période inconnue : {name!r}. Périodes disponibles : {names}")


def iso(d: Any) -> Optional[str]:
    return d.isoformat() if d else None


# ---------------------------------------------------------------------------
# Serveur MCP
# ---------------------------------------------------------------------------

mcp = MCPServer(
    name="pronote",
    title="Pronote",
    instructions=(
        "Accès en lecture au compte Pronote d'un élève de collège (ENT Val-de-Marne). "
        "Pour faire des fiches de révision, commence par `contenu_des_cours` (cahier de "
        "textes : ce qui a été vu en classe) puis `devoirs` et `notes`/`competences` pour "
        "repérer les points faibles. Les dates sont au format AAAA-MM-JJ."
    ),
)

READ_ONLY = {"readOnlyHint": True, "openWorldHint": True}


@mcp.tool(annotations=READ_ONLY)
def profil() -> dict:
    """Infos sur l'élève : nom, classe, établissement, périodes (trimestres) et date du jour."""

    def run(c: Any) -> dict:
        return {
            "eleve": c.info.name,
            "classe": c.info.class_name,
            "etablissement": c.info.establishment,
            "aujourdhui": dt.date.today().isoformat(),
            "periode_actuelle": c.current_period.name,
            "periodes": [
                {"nom": p.name, "debut": iso(p.start.date()), "fin": iso(p.end.date())}
                for p in c.periods
            ],
        }

    return with_client(run)


@mcp.tool(annotations=READ_ONLY)
def contenu_des_cours(
    debut: Optional[str] = None, fin: Optional[str] = None, matiere: Optional[str] = None
) -> list[dict]:
    """Cahier de textes : titre et contenu de chaque cours (ce qui a été fait en classe).

    debut / fin : dates AAAA-MM-JJ (défaut : les 6 dernières semaines jusqu'à aujourd'hui).
    matiere : filtre facultatif, ex. "math", "histoire", "svt", "francais".
    Idéal pour faire des fiches de révision.
    """
    today = dt.date.today()
    d1 = parse_date(debut, today - dt.timedelta(weeks=6))
    d2 = parse_date(fin, today)

    def run(c: Any) -> list[dict]:
        from pronotepy.dataClasses import LessonContent

        # id du cours -> (matière, début) via l'emploi du temps
        meta: dict[str, tuple[Optional[str], Any]] = {}
        for les in c.lessons(d1, d2):
            meta[les.id] = (les.subject.name if les.subject else None, les.start)

        out: list[dict] = []
        seen: set = set()
        w1, w2 = c.get_week(d1), c.get_week(d2)
        step = 4  # Pronote n'aime pas les très grandes plages
        for start in range(w1, w2 + 1, step):
            end = min(start + step - 1, w2)
            resp = c.post(
                "PageCahierDeTexte", 89, {"domaine": {"_T": 8, "V": f"[{start}..{end}]"}}
            )
            for entry in resp["dataSec"]["data"]["ListeCahierDeTextes"]["V"]:
                course_id = entry.get("cours", {}).get("V", {}).get("N")
                subj, when = meta.get(course_id, (None, None))
                if subj is None:
                    subj = entry.get("Matiere", {}).get("V", {}).get("L")
                if when is None or not (d1 <= when.date() <= d2):
                    continue
                if not subject_matches(subj, matiere):
                    continue
                for raw in entry.get("listeContenus", {}).get("V", []):
                    lc = LessonContent(c, raw)
                    if not (lc.title or lc.description):
                        continue
                    key = (course_id, lc.title, lc.description)
                    if key in seen:
                        continue
                    seen.add(key)
                    out.append(
                        {
                            "date": when.date().isoformat(),
                            "matiere": subj,
                            "categorie": lc.category,
                            "titre": lc.title,
                            "contenu": lc.description,
                            "pieces_jointes": [f.name for f in lc.files],
                        }
                    )
        out.sort(key=lambda x: (x["date"], x["matiere"] or ""))
        return out

    return with_client(run)


@mcp.tool(annotations=READ_ONLY)
def devoirs(
    debut: Optional[str] = None, fin: Optional[str] = None, matiere: Optional[str] = None
) -> list[dict]:
    """Travail à faire (devoirs) entre deux dates (défaut : aujourd'hui -> dans 3 semaines)."""
    today = dt.date.today()
    d1 = parse_date(debut, today)
    d2 = parse_date(fin, today + dt.timedelta(weeks=3))

    def run(c: Any) -> list[dict]:
        return [
            {
                "pour_le": iso(h.date),
                "matiere": h.subject.name,
                "consigne": h.description,
                "fait": h.done,
                "pieces_jointes": [f.name for f in h.files],
            }
            for h in c.homework(d1, d2)
            if subject_matches(h.subject.name, matiere)
        ]

    return with_client(run)


@mcp.tool(annotations=READ_ONLY)
def emploi_du_temps(debut: Optional[str] = None, fin: Optional[str] = None) -> list[dict]:
    """Cours prévus entre deux dates (défaut : aujourd'hui -> dans 7 jours), avec contrôles signalés."""
    today = dt.date.today()
    d1 = parse_date(debut, today)
    d2 = parse_date(fin, today + dt.timedelta(days=7))

    def run(c: Any) -> list[dict]:
        lessons = sorted(c.lessons(d1, d2), key=lambda l: l.start)
        return [
            {
                "debut": l.start.isoformat(timespec="minutes"),
                "fin": l.end.isoformat(timespec="minutes") if l.end else None,
                "matiere": l.subject.name if l.subject else None,
                "prof": l.teacher_name,
                "salle": l.classroom,
                "annule": l.canceled,
                "statut": l.status,
                "controle": l.test,
            }
            for l in lessons
        ]

    return with_client(run)


@mcp.tool(annotations=READ_ONLY)
def notes(periode: Optional[str] = None, matiere: Optional[str] = None) -> dict:
    """Notes et moyennes d'une période (défaut : période actuelle, ex. "Trimestre 1")."""

    def run(c: Any) -> dict:
        p = pick_period(c, periode)
        grades = [
            {
                "date": iso(g.date),
                "matiere": g.subject.name,
                "note": g.grade,
                "sur": g.out_of,
                "coef": g.coefficient,
                "moyenne_classe": g.average,
                "min": g.min,
                "max": g.max,
                "intitule": g.comment,
            }
            for g in p.grades
            if subject_matches(g.subject.name, matiere)
        ]
        averages = [
            {
                "matiere": a.subject.name,
                "eleve": a.student,
                "classe": a.class_average,
                "min": a.min,
                "max": a.max,
                "sur": a.out_of,
            }
            for a in p.averages
            if subject_matches(a.subject.name, matiere)
        ]
        try:
            overall = p.overall_average
        except Exception:
            overall = None
        return {"periode": p.name, "moyenne_generale": overall, "moyennes": averages, "notes": grades}

    return with_client(run)


@mcp.tool(annotations=READ_ONLY)
def competences(periode: Optional[str] = None, matiere: Optional[str] = None) -> dict:
    """Évaluations par compétences d'une période (niveaux d'acquisition par item)."""

    def run(c: Any) -> dict:
        p = pick_period(c, periode)
        evals = [
            {
                "date": iso(e.date),
                "matiere": e.subject.name,
                "intitule": e.name,
                "description": e.description,
                "competences": [
                    {"item": a.name, "domaine": a.domain, "niveau": a.level}
                    for a in e.acquisitions
                ],
            }
            for e in p.evaluations
            if subject_matches(e.subject.name, matiere)
        ]
        return {"periode": p.name, "evaluations": evals}

    return with_client(run)


# ---------------------------------------------------------------------------
# Page d'accueil : donne l'URL du connecteur à qui connaît le mot de passe ENT
# ---------------------------------------------------------------------------

PAGE = """<!doctype html><html lang="fr"><meta charset="utf-8">
<meta name="viewport" content="width=device-width,initial-scale=1">
<title>Pronote MCP</title>
<body style="font-family:system-ui;max-width:32rem;margin:2rem auto;padding:0 1rem">
<h1>Pronote MCP</h1>{body}</body></html>"""

FORM = """<p>Le serveur tourne. Tape ton mot de passe ENT pour afficher l'adresse à coller dans Claude.</p>
<form method="post"><input type="password" name="pw" placeholder="Mot de passe ENT"
style="width:100%;padding:.6rem;font-size:1rem"><button style="margin-top:.6rem;padding:.6rem 1rem;font-size:1rem">Afficher</button></form>{err}"""


@mcp.custom_route("/", methods=["GET", "POST"], include_in_schema=False)
async def home(request: Request) -> HTMLResponse:
    if request.method == "POST":
        form = await request.form()
        pw = str(form.get("pw", ""))
        if PASSWORD and hmac.compare_digest(pw.encode(), PASSWORD.encode()):
            url = f"{request.url.scheme}://{request.url.netloc}/{SECRET}/mcp"
            if request.headers.get("x-forwarded-proto") == "https":
                url = url.replace("http://", "https://", 1)
            body = (
                "<p>Copie cette adresse, puis dans Claude : Paramètres → Connecteurs → "
                "Ajouter un connecteur personnalisé.</p>"
                f'<textarea readonly style="width:100%;height:6rem;font-size:1rem">{html.escape(url)}</textarea>'
                "<p><b>Ne la partage avec personne</b> : elle donne accès à ton Pronote.</p>"
            )
            return HTMLResponse(PAGE.format(body=body))
        return HTMLResponse(PAGE.format(body=FORM.format(err="<p style='color:#b00'>Mauvais mot de passe.</p>")), status_code=401)
    return HTMLResponse(PAGE.format(body=FORM.format(err="")))


@mcp.custom_route("/health", methods=["GET"], include_in_schema=False)
async def health(_: Request) -> HTMLResponse:
    return HTMLResponse("ok")


app = mcp.streamable_http_app(
    streamable_http_path=f"/{SECRET}/mcp",
    stateless_http=True,
    json_response=True,
    host="0.0.0.0",
    transport_security=TransportSecuritySettings(enable_dns_rebinding_protection=False),
)

if __name__ == "__main__":
    uvicorn.run(
        app,
        host="0.0.0.0",
        port=int(os.environ.get("PORT", "8000")),
        proxy_headers=True,
        forwarded_allow_ips="*",
    )
