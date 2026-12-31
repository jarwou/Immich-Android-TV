import { Given, Then, When } from '@cucumber/cucumber'
import { byText, waitForVisible } from '@giejay/android-e2e-runner/ui'
import { chooseApiKeySignIn, enterServerAndKey } from '../support/sign_in.js'
import type { ImmichWorld } from '../support/world.js'

Given('the app starts unauthenticated', async () => {
  await waitForVisible(byText('Sign in by API key'))
})

When('I choose to sign in by API key', async () => {
  await chooseApiKeySignIn()
})

When('I enter the Immich server URL and API key', async function (this: ImmichWorld) {
  await enterServerAndKey(this.serverUrlFromDevice, this.requireApiKey())
})

When(
  'I enter the Immich server URL followed by {string} and the API key',
  async function (this: ImmichWorld, path: string) {
    await enterServerAndKey(`${this.serverUrlFromDevice}${path}`, this.requireApiKey())
  },
)

Then('the sign-in screen reports {string}', async (message: string) => {
  await waitForVisible(byText(message), 15_000)
})

Then('I land on the home screen', async () => {
  await waitForVisible(byText('Albums'), 30_000)
})
