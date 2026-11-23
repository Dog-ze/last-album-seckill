export const ALBUM_DESCRIPTION_COLLAPSE_LENGTH = 120

export function shouldCollapseDescription(description) {
  return (description || '').length > ALBUM_DESCRIPTION_COLLAPSE_LENGTH
}
