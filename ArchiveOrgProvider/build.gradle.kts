// Use an integer for version numbers. Bump it every time you change the extension
// so CloudStream offers the update.
version = 1

cloudstream {
    description = "Public-domain feature films from the Internet Archive (archive.org)"
    authors = listOf("bickyz")

    /**
     * Status int as one of the following:
     * 0: Down
     * 1: Ok
     * 2: Slow
     * 3: Beta-only
     **/
    status = 1

    tvTypes = listOf("Movie")
    language = "en"

    iconUrl = "https://www.google.com/s2/favicons?domain=archive.org&sz=%size%"
}
