import { $ } from '@wdio/globals'
import { Key } from '@giejay/android-e2e-runner/keys'
import { byText, dpadSelect, pressKey, waitForVisible } from '@giejay/android-e2e-runner/ui'

export async function chooseApiKeySignIn(): Promise<void> {
  await waitForVisible(byText('Sign in by API key'))
  await dpadSelect(byText('Sign in by API key'))
  await dpadSelect(byText('Continue'))
}

export async function enterServerAndKey(serverUrl: string, apiKey: string): Promise<void> {
  await waitForVisible(byText('Server URL (http[s]://…)'))
  await dpadSelect(byText('Server URL (http[s]://…)'))
  const focusedUrl = await $('android=new UiSelector().focused(true)')
  await focusedUrl.setValue(serverUrl)
  await pressKey(Key.Enter)

  await dpadSelect(byText('API key'))
  const focusedKey = await $('android=new UiSelector().focused(true)')
  await focusedKey.setValue(apiKey)
  await pressKey(Key.Enter)

  await dpadSelect(byText('Submit'))
}

