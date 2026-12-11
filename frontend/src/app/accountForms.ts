export const usernameHint = '用户名须为 3–32 位英文字母、数字或下划线，不区分大小写。'
export const passwordHint = '密码须为 15–128 个字符，空格会原样保留。'

export function validUsername(username: string) {
  return /^[a-zA-Z0-9_]{3,32}$/.test(username.trim())
}

export function validPassword(password: string) {
  const length = [...password].length
  return length >= 15 && length <= 128
}
