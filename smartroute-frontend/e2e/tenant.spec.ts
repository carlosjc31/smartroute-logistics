import { expect, test } from '@playwright/test'
import { login } from './auth'

/** Usuário do realm de desenvolvimento com perfil DISPATCHER e sem o atributo tenant_id. */
const UNLINKED_USER = 'semvinculo.dev'

// @req TEN-030
test('usuário sem transportadora vê o aviso e consegue sair', async ({ page }) => {
  const tripRequests: string[] = []
  page.on('request', (request) => {
    if (new URL(request.url()).pathname === '/api/v1/trips') tripRequests.push(request.method())
  })

  await page.goto('/trips')
  await login(page, UNLINKED_USER)

  await expect(page.getByRole('alert')).toHaveText(
    'Seu usuário não está vinculado a uma transportadora ativa. Fale com o administrador.',
  )
  await expect(page.getByRole('heading', { name: 'Viagens' })).toBeHidden()
  // Sem nova tentativa automática depois do 403
  await page.waitForTimeout(1_500)
  expect(tripRequests).toEqual(['GET'])

  await page.getByRole('button', { name: 'Sair da conta' }).click()
  await page.waitForURL(/\/realms\/smartroute\/protocol\/openid-connect\/(logout|auth)/)
})
