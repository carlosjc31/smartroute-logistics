import type { Page } from '@playwright/test'

const PASSWORD = process.env.E2E_PASSWORD ?? process.env.KEYCLOAK_DEV_USERS_PASSWORD

/** Preenche o login do Keycloak com um usuário de desenvolvimento do realm (mesma senha para todos). */
export async function login(page: Page, username: string) {
  if (!PASSWORD) throw new Error('Defina E2E_PASSWORD (senha dos usuários de desenvolvimento do Keycloak)')
  await page.waitForURL(/\/realms\/smartroute\/protocol\/openid-connect\/auth/)
  await page.locator('#username').fill(username)
  await page.locator('#password').fill(PASSWORD)
  await page.locator('#kc-login').click()
}
