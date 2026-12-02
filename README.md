# caif

![caif](https://img.shields.io/maven-central/v/com.nxoim.caif/core?label=caif)

![badge][badge-android]
![badge][badge-ios]
![badge][badge-js]
![badge][badge-wasm]
![badge][badge-jvm]

CAIF provides you with an alternative way to express your animations, as well as an animation system built on top of it (with a few extras).

> [!IMPORTANT]
Get started by reading [documentation](https://caif.nxoim.com)

CAIF makes your expressions structured:
- What environment details does your animation depend on (like viewport size, layout direction)
- Your target state within the environment (like visible or hidden, in focus or not, and so on)
- The animation behavior itself (i.e. if target is "visible" then center the item and make it opaque)
- And the animation capabilities (like capability to interpret touch, device rotation, calculation of proximity to a target, use case specific capabilities etc.)

Example: an offset animation that requires knowledge about the environment and that's capable of handling requests to prepare the initial velocity before an animation runs.
```kotlin
data class YourAnimationContext(
    val environment: YourAnimationEnvironment,
    val currentTarget: YourTarget
)

data class YourAnimationEnvironment(val viewportSize: Size, val direction: LayoutDirection)

enum class YourTarget { Here, There }

interface SpeedUpCapability { fun prepareSpeed(addedVelocity: Float) }

class YourAnimation : BaseItemAnimation<YourAnimationContext>(), SpeedUpCapability {
    val offset = animateFloat {
        if (this.currentTarget == Here)
            0f
        else
            if (environment.direction == Ltr)
                environment.viewportSize.width
            else
                -environment.viewportSize.width
    }

    override fun prepareSpeed(addedVelocity: Float) {
        offset.prepareVelocity(addedVelocity)
    }

    override val modifier = Modifier.graphicsLayer { translationX = offset.value }

    override fun YourAnimationContext.isVisibleWhen(): Boolean = this.currentTarget == Here
}
```

With CAIF you can build stable abstractions that have concrete expectations, like a navigation stack animator, which can expect an animation to support a variety of capabilities, report visibility, adapt to layout direction, etc. An implementation can look like this:
```mermaid
flowchart LR
    subgraph NAS ["Navigation Animation System"]
            direction LR
        subgraph SetsUp ["Sets Up"]
            direction TB

            Environment
            Context
            Targets
            SC["Supported Capabilities"]
            ASBC["Animation system behavior"]
        end

        BN["Binds with the actual navigation"]
    end

    subgraph ASP ["Animation System Prefab"]
        1["State management"]
        2["Lifecycle management"]
        3["Capability dispatch management"]
    end


    subgraph CC["CAIF Core"]
        1["Animation DSL"]
        2["Animation utilities"]
    end

    ASP --> NAS
    CC --> NAS
    CC --> ASP
```


CAIF provides a package that contains just that, for Decompose navigation. The sample app is based on it, and you can see it in action [here](https://caif.nxoim.com/other/sample/).

[badge-android]: http://img.shields.io/badge/-android-6EDB8D.svg?style=flat

[badge-jvm]: http://img.shields.io/badge/-jvm-DB413D.svg?style=flat

[badge-js]: http://img.shields.io/badge/-js-F8DB5D.svg?style=flat

[badge-js-ir]: https://img.shields.io/badge/support-[IR]-AAC4E0.svg?style=flat

[badge-nodejs]: https://img.shields.io/badge/-nodejs-68a063.svg?style=flat

[badge-linux]: http://img.shields.io/badge/-linux-2D3F6C.svg?style=flat

[badge-windows]: http://img.shields.io/badge/-windows-4D76CD.svg?style=flat

[badge-wasm]: https://img.shields.io/badge/-wasm-624FE8.svg?style=flat

[badge-apple-silicon]: http://img.shields.io/badge/support-[AppleSilicon]-43BBFF.svg?style=flat

[badge-ios]: http://img.shields.io/badge/-ios-CDCDCD.svg?style=flat

[badge-mac]: http://img.shields.io/badge/-macos-111111.svg?style=flat

[badge-watchos]: http://img.shields.io/badge/-watchos-C0C0C0.svg?style=flat

[badge-tvos]: http://img.shields.io/badge/-tvos-808080.svg?style=flat
