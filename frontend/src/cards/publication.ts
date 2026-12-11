export function publicationLabel(isPublic: boolean, placed: boolean) {
  return isPublic ? (placed ? '访客可见' : '放置后公开') : '仅自己可见'
}
