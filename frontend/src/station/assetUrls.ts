const assetPattern = /^\/api\/(?:public\/)?assets\/[a-f0-9]{8}(?:-[a-f0-9]{4}){3}-[a-f0-9]{12}(?:\?variant=mobile)?$/

export const safeAssetUrl = (value?: string | null) => value && assetPattern.test(value) ? value : undefined
