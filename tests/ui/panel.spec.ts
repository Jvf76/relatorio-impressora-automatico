import {
  test,
  expect,
} from "../../frontend/node_modules/@playwright/test/index";
test("login, empty inventory and store form without fake readings", async ({
  page,
}) => {
  let logged = false;
  await page.route("**/api/**", async (route) => {
    const p = new URL(route.request().url()).pathname;
    if (p === "/api/csrf")
      return route.fulfill({
        json: { token: "test-only", header: "X-CSRF-TOKEN" },
      });
    if (p === "/api/login") {
      logged = true;
      return route.fulfill({ status: 204 });
    }
    if (p === "/api/me")
      return route.fulfill({
        status: logged ? 200 : 401,
        json: { name: "admin" },
      });
    if (p === "/api/stores") return route.fulfill({ json: [] });
    return route.fulfill({ status: 404 });
  });
  await page.goto("/");
  await expect(
    page.getByRole("heading", { name: "Acesso administrativo" }),
  ).toBeVisible();
  await page.getByLabel("Usuário", { exact: true }).fill("test");
  await page.getByLabel("Senha", { exact: true }).fill("test");
  await page.getByRole("button", { name: "Entrar", exact: true }).click();
  await expect(page.getByText("Nenhuma loja nesta página")).toBeVisible();
  await page.getByRole("button", { name: "Cadastrar loja" }).click();
  await expect(page.getByRole("dialog")).toBeVisible();
  await expect(
    page.getByLabel("Habilitar envio mensal", { exact: false }),
  ).not.toBeChecked();
  await page.setViewportSize({ width: 390, height: 844 });
  await expect(
    page.getByRole("button", { name: "Salvar", exact: true }),
  ).toBeVisible();
});
test("inventory shows real supplied counter and collector offline", async ({
  page,
}) => {
  await page.route("**/api/**", async (route) => {
    if (route.request().url().includes("/me"))
      return route.fulfill({ json: { name: "admin" } });
    return route.fulfill({
      json: [
        {
          id: "test",
          name: "Loja de teste",
          printer_model: "Lexmark MX511de",
          printer_serial: "TEST123",
          counter: 1216,
          last_seen: null,
          collected_at: "2026-12-01T12:00:00Z",
          enabled: false,
        },
      ],
    });
  });
  await page.goto("/");
  await expect(page.getByText("1.216", { exact: true })).toBeVisible();
  await expect(
    page.getByText("Sem comunicação", { exact: true }),
  ).toBeVisible();
  await page.locator("summary").click();
  await expect(
    page.getByRole("button", { name: "Relatórios", exact: true }),
  ).toBeVisible();
});
