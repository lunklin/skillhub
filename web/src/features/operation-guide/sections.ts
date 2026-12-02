export const operationGuideSections = [
  { id: 'sign-in', steps: ['whenNeeded', 'signIn'] },
  { id: 'find-a-skill', steps: ['search', 'openDetails', 'checkDetails'] },
  { id: 'install-a-skill', steps: ['prepareCli', 'copyCommand', 'authorizeCli', 'checkInstallation'] },
  { id: 'publish-a-skill', steps: ['openForm', 'submit', 'checkStatus'] },
] as const

export type OperationGuideSection = typeof operationGuideSections[number]['id']
