import React, { useEffect, useState } from "react";
import { createRoot } from "react-dom/client";
import "./style.css";
import { CollectionSchedule } from "./CollectionSchedule";
import { Batches } from "./Batches";
type Store = {
  id: string;
  name: string;
  printer_model: string;
  printer_serial: string;
  recipient: string;
  enabled: boolean;
  send_day: number;
  send_hour: number;
  send_minute: number;
  max_age_hours: number;
  next_collection_at?: string | null;
  last_seen: string | null;
  counter: number | null;
  collected_at: string | null;
  revoked: boolean | null;
  warning: string | null;
};
let csrf = { token: "", header: "" };
let sessionGeneration = 0;
const sessionEndedEvent = "uai-session-ended";
const logoutChannel = typeof BroadcastChannel !== "undefined" ? new BroadcastChannel("uai-panel-session") : null;
function clearSession(notify = true) {
  sessionGeneration++;
  csrf = { token: "", header: "" };
  window.dispatchEvent(new Event(sessionEndedEvent));
  if (notify) {
    logoutChannel?.postMessage("logout");
    // Only a nonsensitive notification marker; no token/session data is stored.
    try { localStorage.setItem("uai-panel-logout", String(Date.now())); } catch { /* storage may be disabled */ }
  }
}
if (logoutChannel) logoutChannel.onmessage = e => { if (e.data === "logout") clearSession(false); };
window.addEventListener("storage", e => { if (e.key === "uai-panel-logout") clearSession(false); });
window.addEventListener("pageshow", e => { if (e.persisted) clearSession(); });
async function token() {
  const generation = sessionGeneration;
  const response = await fetch("/api/csrf", { cache: "no-store" });
  if (!response.ok) throw Error("Não foi possível confirmar a sessão. Tente novamente.");
  const next = await response.json();
  if (generation !== sessionGeneration) throw Error("Sessão encerrada.");
  csrf = next;
}
async function api(path: string, method = "GET", data?: unknown) {
  const generation = sessionGeneration;
  if (method !== "GET" && !csrf.token) await token();
  if (generation !== sessionGeneration) throw Error("Sessão encerrada.");
  const r = await fetch("/api/" + path, {
    method,
    cache: "no-store",
    headers: {
      "Content-Type": "application/json",
      ...(method !== "GET" ? { [csrf.header]: csrf.token } : {}),
    },
    body: data === undefined ? undefined : JSON.stringify(data),
  });
  if (generation !== sessionGeneration) throw Error("Sessão encerrada.");
  if (r.status === 401) {
    clearSession();
    throw Error("Entre novamente para continuar.");
  }
  if (!r.ok) {
    const code=await r.clone().json().then(b=>b.code).catch(()=>null);
    const messages:Record<string,string>={RECIPIENT_REQUIRED:"Informe o e-mail que receberá o relatório automático.",SCHEDULE_FIELDS_INVALID:"Confira o dia (1–31), hora (0–23) e minutos (0–59).",SCHEDULE_DATE_INVALID:"Escolha uma data e horário futuros, até um ano à frente (Brasília).",SCHEDULE_MINUTE_REQUIRED:"Informe hora e minutos, sem segundos.",REVOKE_EXISTING_COLLECTOR_FIRST:'Esta loja já possui um coletor ativado. Não é necessário gerar outro código. Use Verificar conexão no aplicativo; não revogue para corrigir uma falha de coleta.',MAIL_DISABLED:'O envio ainda está desativado no servidor. A TI precisa configurar o SMTP.',COLLECTION_ALREADY_RUNNING:'Já existe uma coleta em andamento.',STORE_COUNT_INVALID:'Cadastre ao menos uma loja; limite de 500 lojas por coleta.',INCOMPLETE_CONFIRMATION_REQUIRED:'Existem lojas sem leitura ou alertas. Confira o PDF e confirme o envio incompleto.',BATCH_NOT_SENDABLE:'Esta coleta não está disponível para um novo envio.'};
    if(messages[code]) throw Error(messages[code]);
    throw Error(
      r.status === 401
        ? "Entre novamente para continuar."
        : `Operação não concluída (${r.status}). Confira os dados e tente novamente.`,
    );
  }
  const result = r.status === 204 || r.headers.get("content-length") === "0"
    ? null
    : await r.text().then((t) => (t ? JSON.parse(t) : null));
  if (generation !== sessionGeneration) throw Error("Sessão encerrada.");
  return result;
}
const date = (s: string | null) =>
  s ? new Date(s).toLocaleString("pt-BR", {timeZone:"America/Sao_Paulo"}) : "Sem coleta";
function App() {
  const [historyStore,setHistoryStore]=useState<Store|null>(null);
  const [schedule, setSchedule] = useState<Store | null>(null);
  const [user, setUser] = useState(false),
    [error, setError] = useState(""),
    [stores, setStores] = useState<Store[]>([]),
    [page, setPage] = useState(0),
    [busy, setBusy] = useState(false),
    [edit, setEdit] = useState<Store | {} | null>(null),
    [activation, setActivation] = useState(""),
    [reports, setReports] = useState<any[] | null>(null),
    [deliveries, setDeliveries] = useState<any[] | null>(null);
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
    const clear = () => {
      setUser(false); setStores([]); setActivation(""); setReports(null);
      setDeliveries(null); setEdit(null); setSchedule(null); setHistoryStore(null);
      setPage(0); setError(""); setBusy(false);
    };
    window.addEventListener(sessionEndedEvent, clear);
    return () => window.removeEventListener(sessionEndedEvent, clear);
  }, []);
  useEffect(() => {
    api("me")
      .then(() => setUser(true))
      .catch(() => {});
  }, []);
  useEffect(() => {
    if (user) void task(load);
  }, [user, page]);
  useEffect(() => {
    if (!user) return;
    const check = () => { if (document.visibilityState === "visible") void api("me").catch(() => {}); };
    const timer = window.setInterval(check, 30000);
    window.addEventListener("focus", check);
    document.addEventListener("visibilitychange", check);
    return () => { clearInterval(timer); window.removeEventListener("focus", check); document.removeEventListener("visibilitychange", check); };
  }, [user]);
  useEffect(() => {
    if (error) { const element=document.getElementById('panel-error'); element?.focus(); element?.scrollIntoView({block:'center'}); }
  }, [error]);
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
              const generation = sessionGeneration;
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
              if (generation !== sessionGeneration) return;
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
              try { await api("logout", "POST"); }
              catch { throw Error("Não foi possível confirmar a saída no servidor. Os dados foram ocultados neste navegador; reconecte e saia novamente para invalidar a sessão no servidor."); }
              finally { clearSession(); }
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
          <p id="panel-error" tabIndex={-1} className="error" role="alert">
            {error}
          </p>
        )}
        {busy && <p role="status">Atualizando…</p>}
        {!deliveries && <Batches api={api} />}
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
                    <th>Próxima coleta (Brasília)</th>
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
                        {s.next_collection_at ? new Date(s.next_collection_at).toLocaleString("pt-BR", {timeZone:"America/Sao_Paulo"}) : "Sem agendamento"}
                      </td>
                      <td>
                        <details>
                          <summary>Gerenciar</summary>
                          <div className="actions">
                            <button onClick={() => setSchedule(s)}>Agendar coleta</button>
                            <button onClick={()=>setHistoryStore(s)}>Histórico de coletas</button>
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
                              PDFs coletados
                            </button>
                            <button
                              disabled={busy || s.revoked === false}
                              title={s.revoked === false ? "Este coletor já foi ativado; não precisa de outro código." : "Gerar autorização de uso único"}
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
                              {s.revoked === false ? "Coletor já vinculado" : "Gerar ativação"}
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
                        enabled: false,
                        day: (edit as Store).send_day ?? 1,
                        hour: (edit as Store).send_hour ?? 9,
                        minute: (edit as Store).send_minute ?? 0,
                        maxAgeHours: (edit as Store).max_age_hours ?? 72,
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
                <p>Depois de salvar, use Gerenciar → Agendar coleta para escolher data e horário.</p>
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
        {schedule && <CollectionSchedule store={schedule} api={api} close={()=>setSchedule(null)} changed={load}/> }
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
        {historyStore&&<div className="overlay"><section className="dialog printer-history" role="dialog" aria-modal="true" aria-label="Histórico de coletas"><button type="button" className="quiet" onClick={()=>setHistoryStore(null)}>Fechar histórico</button><Batches api={api} storeId={historyStore.id} storeName={historyStore.name}/></section></div>}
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
