import React, { useEffect, useState } from "react";
import { createRoot } from "react-dom/client";
import "./style.css";
type Store = {
  id: string;
  name: string;
  printer_model: string;
  printer_serial: string;
  recipient: string;
  enabled: boolean;
  send_day: number;
  send_hour: number;
  max_age_hours: number;
  last_seen: string | null;
  counter: number | null;
  collected_at: string | null;
  revoked: boolean | null;
  warning: string | null;
};
let csrf = { token: "", header: "" };
async function token() {
  csrf = await (await fetch("/api/csrf")).json();
}
async function api(path: string, method = "GET", data?: unknown) {
  if (method !== "GET" && !csrf.token) await token();
  const r = await fetch("/api/" + path, {
    method,
    headers: {
      "Content-Type": "application/json",
      ...(method !== "GET" ? { [csrf.header]: csrf.token } : {}),
    },
    body: data === undefined ? undefined : JSON.stringify(data),
  });
  if (!r.ok)
    throw Error(
      r.status === 401
        ? "Entre novamente para continuar."
        : `Operação não concluída (${r.status}). Confira os dados e tente novamente.`,
    );
  return r.status === 204 || r.headers.get("content-length") === "0"
    ? null
    : r.text().then((t) => (t ? JSON.parse(t) : null));
}
const date = (s: string | null) =>
  s ? new Date(s).toLocaleString("pt-BR") : "Sem coleta";
function App() {
  const [user, setUser] = useState(false),
    [error, setError] = useState(""),
    [stores, setStores] = useState<Store[]>([]),
    [page, setPage] = useState(0),
    [busy, setBusy] = useState(false),
    [edit, setEdit] = useState<Store | {} | null>(null),
    [activation, setActivation] = useState(""),
    [reports, setReports] = useState<any[] | null>(null),
    [deliveries, setDeliveries] = useState<any[] | null>(null),
    [release, setRelease] = useState(false);
  async function task(fn: () => Promise<void>) {
    setError("");
    setBusy(true);
    try {
      await fn();
    } catch (e) {
      setError((e as Error).message);
    } finally {
      setBusy(false);
    }
  }
  async function load() {
    setStores(await api("stores?page=" + page));
  }
  useEffect(() => {
    api("me")
      .then(() => setUser(true))
      .catch(() => {});
  }, []);
  useEffect(() => {
    if (user) void task(load);
  }, [user, page]);
  if (!user)
    return (
      <main className="login">
        <div className="brand">
          uai<span>relatórios</span>
        </div>
        <h1>Acesso administrativo</h1>
        <p>Impressoras, leituras e envios das lojas.</p>
        <form
          onSubmit={(e) => {
            e.preventDefault();
            const f = new FormData(e.currentTarget);
            void task(async () => {
              await token();
              const r = await fetch("/api/login", {
                method: "POST",
                headers: { [csrf.header]: csrf.token },
                body: new URLSearchParams({
                  username: String(f.get("username")),
                  password: String(f.get("password")),
                }),
              });
              if (!r.ok)
                throw Error("Login não autorizado. Confira usuário e senha.");
              await token();
              setUser(true);
            });
          }}
        >
          <label>
            Usuário
            <input name="username" autoComplete="username" required />
          </label>
          <label>
            Senha
            <input
              type="password"
              name="password"
              autoComplete="current-password"
              required
            />
          </label>
          <button disabled={busy}>Entrar</button>
        </form>
        <p role="alert">{error}</p>
      </main>
    );
  return (
    <>
      <header>
        <div className="brand">
          uai<span>relatórios</span>
        </div>
        <nav>
          <button onClick={() => setRelease(true)}>Atualizações do app</button>
          <button onClick={() => setDeliveries(null)}>Impressoras</button>
          <button
            onClick={() =>
              void task(async () => setDeliveries(await api("deliveries")))
            }
          >
            Envios
          </button>
        </nav>
        <button
          className="quiet"
          onClick={() =>
            void task(async () => {
              await api("logout", "POST");
              setUser(false);
              setActivation("");
              csrf = { token: "", header: "" };
            })
          }
        >
          Sair
        </button>
      </header>
      <main>
        <div className="heading">
          <div>
            <p className="subtitle">Acompanhamento das lojas</p>
            <h1>
              {deliveries ? "Histórico de envios" : "Impressoras e relatórios"}
            </h1>
            <p>
              O contador é acumulado. A data indica quando a leitura foi
              realizada.
            </p>
          </div>
          <button disabled={busy} onClick={() => setEdit({})}>
            Cadastrar loja
          </button>
        </div>
        {error && (
          <p className="error" role="alert">
            {error}
          </p>
        )}
        {busy && <p role="status">Atualizando…</p>}
        {deliveries ? (
          <section className="table">
            <table>
              <thead>
                <tr>
                  <th>Competência</th>
                  <th>Loja</th>
                  <th>Estado</th>
                  <th>Finalizado em</th>
                </tr>
              </thead>
              <tbody>
                {deliveries.map((d) => (
                  <tr key={d.id}>
                    <td>{d.month}</td>
                    <td>
                      {stores.find((s) => s.id === d.store_id)?.name ??
                        d.store_id}
                    </td>
                    <td>
                      {d.status}
                      {d.status === "UNKNOWN" && (
                        <button
                          onClick={() => {
                            if (
                              confirm(
                                "O e-mail pode já ter sido entregue. Conferiu a caixa de destino e deseja tentar novamente, com risco de duplicação?",
                              )
                            )
                              void task(async () => {
                                await api(
                                  "deliveries/" +
                                    d.id +
                                    "/retry?confirmed=true",
                                  "POST",
                                );
                                setDeliveries(await api("deliveries"));
                              });
                          }}
                        >
                          Reenviar após conferência
                        </button>
                      )}
                    </td>
                    <td>{date(d.finished_at)}</td>
                  </tr>
                ))}
              </tbody>
            </table>
            {!deliveries.length && (
              <p>
                Nenhum envio registrado. Configure a loja e o SMTP antes de
                habilitar o agendamento.
              </p>
            )}
          </section>
        ) : (
          <>
            <section className="table">
              <table>
                <thead>
                  <tr>
                    <th>Loja / impressora</th>
                    <th>Coletor</th>
                    <th>Contador</th>
                    <th>Última leitura</th>
                    <th>Envio mensal</th>
                    <th>Ações</th>
                  </tr>
                </thead>
                <tbody>
                  {stores.map((s) => (
                    <tr key={s.id}>
                      <td>
                        <strong>{s.name}</strong>
                        <small>
                          {s.printer_model} · {s.printer_serial}
                        </small>
                      </td>
                      <td>
                        <span className="status">
                          {s.revoked
                            ? "Revogado"
                            : s.last_seen &&
                                Date.now() - Date.parse(s.last_seen) < 180000
                              ? "Online"
                              : "Sem comunicação"}
                        </span>
                      </td>
                      <td>
                        {s.counter?.toLocaleString("pt-BR") ?? "—"}
                        {s.warning && (
                          <small className="error">
                            Contador diminuiu: revisar
                          </small>
                        )}
                      </td>
                      <td>{date(s.collected_at)}</td>
                      <td>
                        {s.enabled
                          ? `Dia ${s.send_day}, ${s.send_hour}h`
                          : "Desativado"}
                      </td>
                      <td>
                        <details>
                          <summary>Gerenciar</summary>
                          <div className="actions">
                            <button onClick={() => setEdit(s)}>
                              Configurar
                            </button>
                            <button
                              onClick={() =>
                                void task(async () =>
                                  setReports(
                                    await api("reports?storeId=" + s.id),
                                  ),
                                )
                              }
                            >
                              Relatórios
                            </button>
                            <button
                              onClick={() =>
                                void task(async () => {
                                  const a = await api(
                                    "stores/" + s.id + "/activation",
                                    "POST",
                                  );
                                  setActivation(a.token);
                                })
                              }
                            >
                              Gerar ativação
                            </button>
                            <button
                              onClick={() => {
                                if (
                                  confirm(
                                    "Revogar o coletor desta loja? Ele deixará de enviar dados.",
                                  )
                                )
                                  void task(async () => {
                                    await api(
                                      "stores/" + s.id + "/revoke",
                                      "POST",
                                    );
                                    await load();
                                  });
                              }}
                            >
                              Revogar coletor
                            </button>
                          </div>
                        </details>
                      </td>
                    </tr>
                  ))}
                </tbody>
              </table>
              {!stores.length && (
                <div className="empty">
                  <h2>Nenhuma loja nesta página</h2>
                  <p>
                    Cadastre o modelo e o número de série para vincular o
                    coletor.
                  </p>
                </div>
              )}
            </section>
            <footer>
              <button
                disabled={!page || busy}
                onClick={() => setPage(page - 1)}
              >
                Anterior
              </button>
              <span>Página {page + 1}</span>
              <button
                disabled={stores.length < 25 || busy}
                onClick={() => setPage(page + 1)}
              >
                Próxima
              </button>
            </footer>
          </>
        )}
        {release && (
          <div className="overlay">
            <section
              className="dialog"
              role="dialog"
              aria-modal="true"
              aria-label="Publicar atualização"
            >
              <h2>Publicar atualização do coletor</h2>
              <p>
                Somente pacotes assinados pelo editor previamente autorizado são
                aceitos pelo aplicativo. O LAB inicial bloqueia atualizações até
                configurar esse certificado.
              </p>
              <form
                onSubmit={(e) => {
                  e.preventDefault();
                  const f = new FormData(e.currentTarget);
                  void task(async () => {
                    await api("release", "PUT", {
                      version: f.get("version"),
                      url: f.get("url"),
                      sha256: f.get("sha256"),
                      size: Number(f.get("size")),
                    });
                    setRelease(false);
                  });
                }}
              >
                <label>
                  Versão
                  <input
                    name="version"
                    placeholder="0.2.0"
                    pattern="[0-9]+\.[0-9]+\.[0-9]+"
                    required
                  />
                </label>
                <label>
                  Endereço HTTPS do instalador
                  <input name="url" type="url" required />
                </label>
                <label>
                  SHA-256
                  <input name="sha256" pattern="[a-fA-F0-9]{64}" required />
                </label>
                <label>
                  Tamanho em bytes
                  <input
                    name="size"
                    type="number"
                    min="1"
                    max="536870912"
                    required
                  />
                </label>
                <button disabled={busy}>Publicar</button>
                <button type="button" onClick={() => setRelease(false)}>
                  Cancelar
                </button>
                {error && <p role="alert">{error}</p>}
              </form>
            </section>
          </div>
        )}
        {edit && (
          <div className="overlay">
            <section
              className="dialog"
              role="dialog"
              aria-modal="true"
              aria-label="Configurar loja"
            >
              <h2>Configurar loja</h2>
              {error && <p role="alert">{error}</p>}
              <form
                onSubmit={(e) => {
                  e.preventDefault();
                  const f = new FormData(e.currentTarget);
                  void task(async () => {
                    const id = (edit as Store).id;
                    await api(
                      id ? "stores/" + id : "stores",
                      id ? "PUT" : "POST",
                      {
                        name: f.get("name"),
                        model: f.get("model"),
                        serial: f.get("serial"),
                        recipient: f.get("recipient"),
                        enabled: f.get("enabled") === "on",
                        day: Number(f.get("day")),
                        hour: Number(f.get("hour")),
                        maxAgeHours: Number(f.get("age")),
                      },
                    );
                    setEdit(null);
                    await load();
                  });
                }}
              >
                {[
                  ["name", "Nome da loja", "name"],
                  ["model", "Modelo exato", "printer_model"],
                  ["serial", "Número de série", "printer_serial"],
                  ["recipient", "E-mail de destino", "recipient"],
                ].map(([n, l, k]) => (
                  <label key={n}>
                    {l}
                    <input
                      name={n}
                      type={n === "recipient" ? "email" : "text"}
                      required={n !== "recipient"}
                      defaultValue={(edit as any)[k] ?? ""}
                    />
                  </label>
                ))}
                <div className="columns">
                  <label>
                    Dia (1–28)
                    <input
                      name="day"
                      type="number"
                      min="1"
                      max="28"
                      defaultValue={(edit as Store).send_day ?? 1}
                      required
                    />
                  </label>
                  <label>
                    Hora (Brasília)
                    <input
                      name="hour"
                      type="number"
                      min="0"
                      max="23"
                      defaultValue={(edit as Store).send_hour ?? 9}
                      required
                    />
                  </label>
                  <label>
                    Leitura até (horas)
                    <input
                      name="age"
                      type="number"
                      min="1"
                      max="168"
                      defaultValue={(edit as Store).max_age_hours ?? 72}
                      required
                    />
                  </label>
                </div>
                <label className="check">
                  <input
                    type="checkbox"
                    name="enabled"
                    defaultChecked={(edit as Store).enabled ?? false}
                  />
                  Habilitar envio mensal (SMTP também deve estar habilitado)
                </label>
                <button disabled={busy}>Salvar</button>
                <button
                  type="button"
                  className="quiet"
                  onClick={() => setEdit(null)}
                >
                  Cancelar
                </button>
              </form>
            </section>
          </div>
        )}
        {activation && (
          <div className="overlay">
            <section
              className="dialog"
              role="dialog"
              aria-modal="true"
              aria-label="Ativação"
            >
              <h2>Ativar o coletor da loja</h2>
              <p>
                Uso único, válido por 10 minutos. Cole no aplicativo do
                computador da loja.
              </p>
              <input
                aria-label="Token temporário"
                readOnly
                value={activation}
              />
              <button
                onClick={() =>
                  void task(async () => {
                    await navigator.clipboard.writeText(activation);
                  })
                }
              >
                Copiar token
              </button>
              <button onClick={() => setActivation("")}>
                Fechar e ocultar
              </button>
            </section>
          </div>
        )}
        {reports && (
          <div className="overlay">
            <section
              className="dialog"
              role="dialog"
              aria-modal="true"
              aria-label="Relatórios"
            >
              <h2>Últimos 25 relatórios</h2>
              {reports.length ? (
                reports.map((r) => (
                  <p key={r.id}>
                    <a href={"/api/reports/" + r.id + "/pdf"}>
                      {date(r.collected_at)} —{" "}
                      {Number(r.counter).toLocaleString("pt-BR")} lados · PDF
                    </a>
                  </p>
                ))
              ) : (
                <p>Nenhuma leitura recebida.</p>
              )}
              <button onClick={() => setReports(null)}>Fechar</button>
            </section>
          </div>
        )}
      </main>
    </>
  );
}
createRoot(document.getElementById("root")!).render(<App />);
