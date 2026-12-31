fetch() {
    if test -f "$2" && echo "$3  $2" | sha256sum -c --quiet 2>/dev/null; then
        return 0
    fi
    curl -fsSL --retry 3 "$1" -o "$2.part"
    mv "$2.part" "$2"
    echo "$3  $2" | sha256sum -c
}
