package beyond

class InMemoryProfileRepository : ProfileRepository {
    private val profiles = linkedMapOf<Long, Profile>()
    private var nextId = 1L

    @Synchronized override fun all(): List<Profile> = profiles.values.toList()

    @Synchronized override fun find(id: Long): Profile? = profiles[id]

    @Synchronized override fun create(name: String): Profile =
        Profile(id = nextId++, name = name).also { profiles[it.id] = it }

    @Synchronized override fun save(profile: Profile) {
        profiles[profile.id] = profile
    }

    @Synchronized override fun update(id: Long, change: (Profile) -> Profile): Profile? =
        profiles[id]?.let(change)?.also(::save)
}
